package io.github.lengsukq.opaldesk.daemon.stream;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;
import java.util.ArrayList;
import java.util.List;

/** Advertise only SDR surface hardware encoder modes reported by this device. */
public final class GameStreamEncoderCapabilities {
    private final List<MediaCodecInfo.VideoCapabilities> avc=new ArrayList<>();
    private final List<MediaCodecInfo.VideoCapabilities> hevc=new ArrayList<>();
    private int maxW=1920,maxH=1080,maxFps=60,maxHevcPixels;
    static GameStreamEncoderCapabilities detect(){
        var out=new GameStreamEncoderCapabilities();
        for(var info:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
            if(!info.isEncoder()||!info.isHardwareAccelerated())continue;
            for(String mime:info.getSupportedTypes()){
                List<MediaCodecInfo.VideoCapabilities> list;
                if("video/avc".equalsIgnoreCase(mime))list=out.avc;
                else if("video/hevc".equalsIgnoreCase(mime))list=out.hevc;
                else continue;
                try{
                    var caps=info.getCapabilitiesForType(mime);
                    boolean surface=false;
                    for(int format:caps.colorFormats)if(format==MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)surface=true;
                    if(surface&&caps.getVideoCapabilities()!=null)list.add(caps.getVideoCapabilities());
                }catch(RuntimeException ignored){}
            }
        }
        for(int[] mode:new int[][]{{1280,720},{1920,1080},{2560,1440},{3840,2160}}){
            for(int fps:new int[]{30,60,90,120}){
                boolean a=supports(out.avc,mode[0],mode[1],fps);
                boolean h=supports(out.hevc,mode[0],mode[1],fps);
                if(a||h){
                    out.maxW=Math.max(out.maxW,mode[0]);
                    out.maxH=Math.max(out.maxH,mode[1]);
                    out.maxFps=Math.max(out.maxFps,fps);
                }
                if(h)out.maxHevcPixels=Math.max(out.maxHevcPixels,mode[0]*mode[1]);
            }
        }
        return out;
    }
    private static boolean supports(List<MediaCodecInfo.VideoCapabilities> list,int w,int h,int fps){
        for(var cap:list)try{if(cap.areSizeAndRateSupported(w,h,fps))return true;}catch(RuntimeException ignored){}
        return false;
    }
    boolean available(){return supports(avc,1280,720,30)||supports(avc,1920,1080,30);}
    public boolean supports(GameStreamStreamConfig config){
        return supports(config.codec==0?avc:hevc,config.width,config.height,config.fps);
    }
    public GameStreamStreamConfig.Limits limits(){
        return new GameStreamStreamConfig.Limits(maxW,maxH,maxFps,80_000,maxHevcPixels>0);
    }
    int codecSupport(){return 1|(maxHevcPixels>0?0x100:0);}
    int hevcPixels(){return maxHevcPixels;}
}
