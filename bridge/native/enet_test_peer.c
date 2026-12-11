#include <enet/enet.h>
#include <arpa/inet.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

int main(int argc, char **argv) {
    if (argc != 3 || enet_initialize() != 0) return 2;
    ENetHost *host = enet_host_create(AF_INET, NULL, 1, 32, 0, 0);
    if (!host) return 3;
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    addr.sin_port = htons((uint16_t)strtoul(argv[1], NULL, 10));
    ENetAddress address;
    memset(&address, 0, sizeof(address));
    if (enet_address_set_address(&address, (struct sockaddr *)&addr, sizeof(addr)) != 0) return 4;
    ENetPeer *peer = enet_host_connect(host, &address, 32, (uint32_t)strtoul(argv[2], NULL, 10));
    if (!peer) return 5;
    int result = 6;
    uint32_t started = enet_time_get();
    while (enet_time_get() - started < 6000) {
        ENetEvent event;
        int rc = enet_host_service(host, &event, 30);
        if (rc < 0) break;
        if (rc == 0) continue;
        if (event.type == ENET_EVENT_TYPE_CONNECT) {
            unsigned char data[] = {0x11,0x22,0x33};
            ENetPacket *packet = enet_packet_create(data, sizeof(data), ENET_PACKET_FLAG_RELIABLE);
            if (!packet || enet_peer_send(peer, 3, packet) != 0) break;
            enet_host_flush(host);
        } else if (event.type == ENET_EVENT_TYPE_RECEIVE) {
            int valid = event.channelID == 3 && event.packet->dataLength == 3
                    && memcmp(event.packet->data, "\x44\x55\x66", 3) == 0;
            enet_packet_destroy(event.packet);
            if (valid) { result = 0; enet_peer_disconnect_now(peer, 0); break; }
        } else if (event.type == ENET_EVENT_TYPE_DISCONNECT) { break; }
    }
    enet_host_destroy(host);
    enet_deinitialize();
    return result;
}
