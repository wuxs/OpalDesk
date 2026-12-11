#include <jni.h>
#include <enet/enet.h>
#include <arpa/inet.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

/* One host and one authenticated launch peer. All operations are serialized by
 * GameStreamEnetTransport; no JNI callbacks or unbounded native queues. */
typedef struct {
    ENetHost *host;
    ENetPeer *peer;
    struct in_addr expected_ip;
    uint32_t expected_data;
} OpalEnet;

#define JNI_METHOD(name) Java_io_github_lengsukq_opaldesk_daemon_stream_gamestream_GameStreamEnetTransport_##name
#define MAX_WIRE 8192

/* Independent JNI ABI: bump when the exported native contract changes. */
JNIEXPORT jint JNICALL Java_io_github_lengsukq_opaldesk_daemon_stream_gamestream_GameStreamNativeLibrary_nativeAbiVersion(
        JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return 1;
}

static int numeric_ip(JNIEnv *env, jstring str, struct in_addr *ip) {
    if (!str) return 0;
    const char *text = (*env)->GetStringUTFChars(env, str, NULL);
    if (!text) return 0;
    int ok = inet_pton(AF_INET, text, ip) == 1;
    (*env)->ReleaseStringUTFChars(env, str, text);
    return ok;
}

static int peer_matches(OpalEnet *state, ENetPeer *peer, uint32_t data) {
    if (!peer || peer->address.address.ss_family != AF_INET || data != state->expected_data) return 0;
    const struct sockaddr_in *addr = (const struct sockaddr_in *)&peer->address.address;
    return addr->sin_addr.s_addr == state->expected_ip.s_addr;
}

JNIEXPORT jlong JNICALL JNI_METHOD(openNative)(JNIEnv *env, jclass cls,
        jstring bind_ip, jint port, jstring peer_ip, jlong connect_data) {
    (void)cls;
    if (port < 0 || port > 65535 || connect_data < 0 || connect_data > UINT32_MAX) return 0;
    struct sockaddr_in bind_addr;
    memset(&bind_addr, 0, sizeof(bind_addr));
    bind_addr.sin_family = AF_INET;
    bind_addr.sin_port = htons((uint16_t)port);
    struct in_addr expected;
    if (!numeric_ip(env, bind_ip, &bind_addr.sin_addr) || !numeric_ip(env, peer_ip, &expected)) return 0;
    ENetAddress address;
    memset(&address, 0, sizeof(address));
    if (enet_address_set_address(&address, (struct sockaddr *)&bind_addr, sizeof(bind_addr)) != 0) return 0;
    if (enet_initialize() != 0) return 0;
    OpalEnet *state = calloc(1, sizeof(*state));
    if (!state) { enet_deinitialize(); return 0; }
    state->host = enet_host_create(AF_INET, &address, 1, 48, 0, 0);
    if (!state->host) {
        free(state);
        enet_deinitialize();
        return 0;
    }
    state->expected_ip = expected;
    state->expected_data = (uint32_t)connect_data;
    state->host->maximumPacketSize = MAX_WIRE;
    state->host->maximumWaitingData = 128 * 1024;
    return (jlong)(intptr_t)state;
}

JNIEXPORT jint JNICALL JNI_METHOD(portNative)(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    OpalEnet *state = (OpalEnet *)(intptr_t)handle;
    if (!state) return -1;
    ENetAddress address;
    if (enet_socket_get_address(state->host->socket, &address) != 0
            || address.address.ss_family != AF_INET) return -1;
    return ntohs(((struct sockaddr_in *)&address.address)->sin_port);
}

/* Event buffer: first byte 1=connect, 2=disconnect, 3=message, second byte channel.
 * Return 0 on timeout, negative on I/O failure. */
JNIEXPORT jint JNICALL JNI_METHOD(pollNative)(JNIEnv *env, jclass cls,
        jlong handle, jbyteArray output, jint timeout) {
    (void)cls;
    OpalEnet *state = (OpalEnet *)(intptr_t)handle;
    if (!state || !output || (*env)->GetArrayLength(env, output) < MAX_WIRE + 2
            || timeout < 0 || timeout > 50) return -1;
    ENetEvent event;
    int rc = enet_host_service(state->host, &event, (enet_uint32)timeout);
    if (rc <= 0) return rc;
    jbyte header[2] = {0, (jbyte)event.channelID};
    switch (event.type) {
        case ENET_EVENT_TYPE_CONNECT:
            if (state->peer || !peer_matches(state, event.peer, event.data)) {
                enet_peer_disconnect_now(event.peer, 0);
                return 0;
            }
            state->peer = event.peer;
            enet_peer_timeout(state->peer, 8, 1000, 5000);
            header[0] = 1;
            (*env)->SetByteArrayRegion(env, output, 0, 2, header);
            return 2;
        case ENET_EVENT_TYPE_DISCONNECT:
            if (state->peer != event.peer) return 0;
            state->peer = NULL;
            header[0] = 2;
            (*env)->SetByteArrayRegion(env, output, 0, 2, header);
            return 2;
        case ENET_EVENT_TYPE_RECEIVE: {
            ENetPacket *packet = event.packet;
            if (!packet) return -1;
            size_t length = packet->dataLength;
            if (event.peer != state->peer || length == 0 || length > MAX_WIRE) {
                enet_packet_destroy(packet);
                return 0;
            }
            header[0] = 3;
            (*env)->SetByteArrayRegion(env, output, 0, 2, header);
            (*env)->SetByteArrayRegion(env, output, 2, (jsize)length, (const jbyte *)packet->data);
            enet_packet_destroy(packet);
            return (jint)length + 2;
        }
        default: return 0;
    }
}

JNIEXPORT jboolean JNICALL JNI_METHOD(sendNative)(JNIEnv *env, jclass cls,
        jlong handle, jint channel, jbyteArray bytes, jboolean reliable) {
    (void)cls;
    OpalEnet *state = (OpalEnet *)(intptr_t)handle;
    if (!state || !state->peer || !bytes || channel < 0
            || (size_t)channel >= state->peer->channelCount) return JNI_FALSE;
    jsize length = (*env)->GetArrayLength(env, bytes);
    if (length <= 0 || length > MAX_WIRE) return JNI_FALSE;
    /* Backpressure rather than unbounded reliable-command buffering. */
    if (state->peer->reliableDataInTransit > 128 * 1024
            || enet_list_size(&state->peer->outgoingCommands) > 256
            || enet_list_size(&state->peer->outgoingSendReliableCommands) > 256) return JNI_FALSE;
    ENetPacket *packet = enet_packet_create(NULL, (size_t)length,
            reliable ? ENET_PACKET_FLAG_RELIABLE : 0);
    if (!packet) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, bytes, 0, length, (jbyte *)packet->data);
    if ((*env)->ExceptionCheck(env) || enet_peer_send(state->peer, (enet_uint8)channel, packet) != 0) {
        enet_packet_destroy(packet);
        return JNI_FALSE;
    }
    enet_host_flush(state->host);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL JNI_METHOD(closeNative)(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    OpalEnet *state = (OpalEnet *)(intptr_t)handle;
    if (!state) return;
    if (state->peer) enet_peer_disconnect_now(state->peer, 0);
    enet_host_destroy(state->host);
    free(state);
    enet_deinitialize();
}
