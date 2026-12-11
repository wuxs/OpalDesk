#include <jni.h>
#include <stdint.h>
#include <time.h>
#include <errno.h>
#ifdef __APPLE__
#include <mach/mach_time.h>
#endif
#include "opus.h"

#define JNI_OPUS(name) Java_io_github_lengsukq_opaldesk_daemon_stream_gamestream_GameStreamOpusEncoder_##name

JNIEXPORT jlong JNICALL JNI_OPUS(nativeCreate)(JNIEnv *env, jclass type, jint bitrate) {
    (void)env; (void)type;
    if (bitrate < 64000 || bitrate > 512000) return 0;
    int error = 0;
    OpusEncoder *enc = opus_encoder_create(48000, 2, OPUS_APPLICATION_RESTRICTED_LOWDELAY, &error);
    if (!enc || error != OPUS_OK) return 0;
    if (opus_encoder_ctl(enc, OPUS_SET_BITRATE(bitrate)) != OPUS_OK ||
        opus_encoder_ctl(enc, OPUS_SET_VBR(0)) != OPUS_OK ||
        opus_encoder_ctl(enc, OPUS_SET_DTX(0)) != OPUS_OK ||
        opus_encoder_ctl(enc, OPUS_SET_FORCE_CHANNELS(2)) != OPUS_OK ||
        opus_encoder_ctl(enc, OPUS_SET_COMPLEXITY(5)) != OPUS_OK) {
        opus_encoder_destroy(enc); return 0;
    }
    return (jlong)(intptr_t)enc;
}

JNIEXPORT void JNICALL Java_io_github_lengsukq_opaldesk_daemon_stream_gamestream_GameStreamAudioClock_nativeWait(
        JNIEnv *env, jclass type, jlong nanos) {
    (void)env; (void)type;
    if (nanos <= 0 || nanos > 10000000) return;
#ifdef __APPLE__
    mach_timebase_info_data_t info;
    if (mach_timebase_info(&info) == KERN_SUCCESS && info.numer != 0) {
        uint64_t ticks = (uint64_t)nanos * info.denom / info.numer;
        mach_wait_until(mach_absolute_time() + ticks);
    }
#else
    struct timespec deadline;
    if (clock_gettime(CLOCK_MONOTONIC, &deadline) != 0) return;
    deadline.tv_nsec += nanos;
    if (deadline.tv_nsec >= 1000000000L) {
        deadline.tv_sec++;
        deadline.tv_nsec -= 1000000000L;
    }
    while (clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &deadline, NULL) == EINTR) {}
#endif
}

JNIEXPORT jint JNICALL JNI_OPUS(nativeEncode)(JNIEnv *env, jclass type, jlong handle,
        jshortArray pcm, jint frames, jbyteArray output) {
    (void)type;
    if (!handle || !pcm || !output || (frames != 240 && frames != 480) ||
        (*env)->GetArrayLength(env, pcm) != frames * 2 ||
        (*env)->GetArrayLength(env, output) < 1275) return OPUS_BAD_ARG;
    opus_int16 samples[960];
    unsigned char bytes[1275];
    (*env)->GetShortArrayRegion(env, pcm, 0, frames*2, samples);
    if ((*env)->ExceptionCheck(env)) return OPUS_INTERNAL_ERROR;
    int length = opus_encode((OpusEncoder *)(intptr_t)handle, samples, frames, bytes, sizeof(bytes));
    if (length > 0) (*env)->SetByteArrayRegion(env, output, 0, length, (jbyte *)bytes);
    return length;
}

JNIEXPORT void JNICALL JNI_OPUS(nativeDestroy)(JNIEnv *env, jclass type, jlong handle) {
    (void)env; (void)type;
    if (handle) opus_encoder_destroy((OpusEncoder *)(intptr_t)handle);
}
