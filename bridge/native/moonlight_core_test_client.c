#include "Limelight.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdatomic.h>
#include <stdarg.h>
#include <unistd.h>

static atomic_int video_count, audio_count, terminated;
static int video_setup(int format,int w,int h,int rate,void* ctx,int flags) {
    return format==VIDEO_FORMAT_H264 && w==1280 && h==720 ? 0 : -1;
}
static int video_frame(PDECODE_UNIT unit) {
    if (unit && unit->fullLength>0) atomic_fetch_add(&video_count,1);
    return DR_OK;
}
static int audio_setup(int config,const POPUS_MULTISTREAM_CONFIGURATION opus,void* ctx,int flags) {
    return opus->sampleRate==48000 && opus->channelCount==2 ? 0 : -1;
}
static void audio_frame(char *sample,int len) {
    if(sample&&len>0) atomic_fetch_add(&audio_count,1);
}
static void stage_failed(int stage,int error){fprintf(stderr,"stage_failed=%s error=%d\n",LiGetStageName(stage),error);}
static void log_message(const char *fmt,...) {
    va_list ap;va_start(ap,fmt);vfprintf(stderr,fmt,ap);va_end(ap);
}
static void termination(int error){atomic_store(&terminated,1);fprintf(stderr,"terminated=%d\n",error);}
int main(int argc,char** argv) {
    if(argc!=2)return 2;
    SERVER_INFORMATION server;STREAM_CONFIGURATION config;
    CONNECTION_LISTENER_CALLBACKS cl;DECODER_RENDERER_CALLBACKS vr;AUDIO_RENDERER_CALLBACKS ar;
    LiInitializeServerInformation(&server);LiInitializeStreamConfiguration(&config);
    LiInitializeConnectionCallbacks(&cl);LiInitializeVideoCallbacks(&vr);LiInitializeAudioCallbacks(&ar);
    server.address="127.0.0.1";server.serverInfoAppVersion="7.1.431.-1";
    server.serverInfoGfeVersion="3.23.0.74";server.rtspSessionUrl=argv[1];server.serverCodecModeSupport=SCM_H264;
    config.width=1280;config.height=720;config.fps=60;config.bitrate=10000;config.packetSize=1024;
    config.streamingRemotely=STREAM_CFG_LOCAL;config.audioConfiguration=AUDIO_CONFIGURATION_STEREO;
    config.supportedVideoFormats=VIDEO_FORMAT_H264;config.encryptionFlags=ENCFLG_ALL;
    memset(config.remoteInputAesKey,0x42,16);
    config.remoteInputAesIv[3]=100;
    vr.setup=video_setup;vr.submitDecodeUnit=video_frame;
    ar.init=audio_setup;ar.decodeAndPlaySample=audio_frame;
    cl.stageFailed=stage_failed;cl.logMessage=log_message;cl.connectionTerminated=termination;
    int result=LiStartConnection(&server,&config,&cl,&vr,&ar,NULL,0,NULL,0);
    if(result){fprintf(stderr,"start_failed=%d\n",result);return 3;}
    LiSendKeyboardEvent(0x8041,0x03,0);
    LiSendKeyboardEvent(0x8041,0x04,0);
    for(int i=0;i<100&&!atomic_load(&terminated);i++){
        if(atomic_load(&video_count)>0&&atomic_load(&audio_count)>0)break;
        usleep(50000);
    }
    int ok=atomic_load(&video_count)>0&&atomic_load(&audio_count)>0&&!atomic_load(&terminated);
    printf("video_units=%d audio_packets=%d\n",atomic_load(&video_count),atomic_load(&audio_count));
    LiStopConnection();
    return ok?0:4;
}
