package io.github.lengsukq.opaldesk.ui

import android.widget.Toast
import android.view.Display
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.MoonlightHostState
import io.github.lengsukq.opaldesk.readMoonlightHostState
import io.github.lengsukq.opaldesk.moonlightCommand
import io.github.lengsukq.opaldesk.cast.OpalPeerCastMutex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Android device sends only. This entry is hidden in non-preview distributions. */
@Composable
internal fun MoonlightSharingSection(connected:Boolean,isZh:Boolean,showDiagnostics:Boolean=true){
    val ctx=LocalContext.current
    val onPhone=LocalView.current.display?.displayId==Display.DEFAULT_DISPLAY
    val scope=rememberCoroutineScope()
    var state by remember { mutableStateOf(MoonlightHostState()) }
    var busy by remember { mutableStateOf(false) }
    val role by OpalPeerCastMutex.roleFlow.collectAsState()
    LaunchedEffect(connected){
        if(!connected){state=MoonlightHostState();return@LaunchedEffect}
        while(true){
            val latest=withContext(Dispatchers.IO){BridgeClient.readMoonlightHostState()}
            if(!busy)state=latest
            delay(if(latest.enabled)1000 else 3000)
        }
    }
    if(!state.available)return
    fun command(op:Int,id:String="",pin:String=""){
        if(busy)return
        busy=true
        scope.launch {
            try{
                val result=withContext(Dispatchers.IO){BridgeClient.moonlightCommand(op,id,pin)}
                state=withContext(Dispatchers.IO){BridgeClient.readMoonlightHostState()}
                if(result.isNotEmpty()){
                    val message=when(result){
                        "lan_unavailable"->if(isZh)"请连接 Wi-Fi 或局域网网线" else "Connect to a local Wi-Fi or Ethernet network"
                        "expired"->if(isZh)"配对请求已失效，请重试" else "Pairing expired; try again"
                        else->if(isZh)"操作失败，请检查引擎、局域网和日志" else "Operation failed; check engine, LAN and logs"
                    }
                    Toast.makeText(ctx,message,Toast.LENGTH_LONG).show()
                }
            }finally{busy=false}
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(OpalPalette.ChipFill).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        OpalSwitchRow(title=if(isZh)"Moonlight 投屏（实验性）" else "Moonlight streaming (experimental)",
            subtitle=if(isZh)"将本机 DeX 桌面发送到 Moonlight 客户端，仅限局域网" else "Send this DeX desktop to Moonlight clients on the LAN",
            checked=state.enabled,enabled=connected&&onPhone&&!busy&&(!role.isReceiving||state.enabled),
            onCheckedChange={enabled->if(!enabled||!OpalPeerCastMutex.isReceivingActive)command(if(enabled)1 else 2)})
        if(!onPhone)OpalText(text=if(isZh)"请在手机主屏启用服务及批准配对。" else "Enable and approve pairing on the phone screen.",
            fontSize=11.sp,color=OpalPalette.TextMuted)
        if(state.enabled){
            OpalText(text=if(state.playing){if(isZh)"投屏已连接" else "Streaming"}else if(state.active){
                if(isZh)"正在建立桌面会话" else "Starting desktop session"
            }else{if(isZh)"等待 Moonlight 连接" else "Waiting for Moonlight"},
                fontSize=12.sp,color=OpalPalette.TextSecondary)
            OpalText(text=state.address, fontSize=15.sp)
            if(showDiagnostics) state.stats?.let{s->
                if(s.width>0&&s.height>0)OpalText(text="${s.width}×${s.height} @ ${s.fps} Hz · ${s.dpi} DPI",
                    fontSize=12.sp,color=OpalPalette.TextSecondary)
                OpalText(text=if(isZh)"平均发送 ${s.avgFps.toInt()} FPS · ${s.wireKbps.toInt()} kbps · 编码目标 ${s.encoderKbps} kbps"
                    else "Avg sent ${s.avgFps.toInt()} FPS · ${s.wireKbps.toInt()} kbps · Encoder target ${s.encoderKbps} kbps",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
                OpalText(text=if(isZh)"编码 ${s.audioBackend} · Wi-Fi 锁 ${if(s.wifiLatencyLockHeld)"持有" else "未持有"} · 硬件时钟 ${s.audioCaptureClockPpm}ppm (${s.audioCaptureClockObservations}次)"
                    else "Codec ${s.audioBackend} · Wi-Fi lock ${s.wifiLatencyLockHeld} · HW clock ${s.audioCaptureClockPpm}ppm (${s.audioCaptureClockObservations})",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
                OpalText(text=if(isZh)"采集最大 ${s.audioCaptureMaxUs}μs · 编码均值 ${s.audioEncodeAvgUs}μs · 发送均值/最大 ${s.audioWireAvgUs}/${s.audioWireMaxUs}μs · 排队最大 ${s.audioQueueMaxUs}μs"
                    else "Capture max ${s.audioCaptureMaxUs}us · Encode avg ${s.audioEncodeAvgUs}us · Wire avg/max ${s.audioWireAvgUs}/${s.audioWireMaxUs}us · Queue max ${s.audioQueueMaxUs}us",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
                OpalText(text=if(isZh)"音频 ${s.audioPacketsPerSecond.toInt()}包/秒 · 最大间隔 ${s.audioMaxSendGapMs}ms · 最大编码耗时 ${s.audioMaxEncodeMs}ms"
                    else "Audio ${s.audioPacketsPerSecond.toInt()} packets/s · Max gap ${s.audioMaxSendGapMs}ms · Max encode ${s.audioMaxEncodeMs}ms",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
                OpalText(text=if(isZh)"编码缓冲 ${s.audioEncodedBufferedMs}ms · 编码欠载 ${s.audioEncoderStarvations} · 时钟纠偏 ${s.audioClockCorrectedSamples}采样"
                    else "Encoded buffer ${s.audioEncodedBufferedMs}ms · Encoder starvation ${s.audioEncoderStarvations} · Clock correction ${s.audioClockCorrectedSamples} samples",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
                OpalText(text=if(isZh)"音频间隔超 10/20/40ms：${s.audioGapsOver10Ms}/${s.audioGapsOver20Ms}/${s.audioGapsOver40Ms}"
                    else "Audio gaps >10/20/40ms: ${s.audioGapsOver10Ms}/${s.audioGapsOver20Ms}/${s.audioGapsOver40Ms}",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
                OpalText(text=if(isZh)"音频缓冲 ${s.audioBufferedMs}ms · 欠载 ${s.audioUnderflows} · 迟发 ${s.audioLatePackets} · 丢帧 ${s.audioDroppedFrames} · 静音帧 ${s.audioSilentFrames}"
                    else "Audio buffer ${s.audioBufferedMs}ms · Underruns ${s.audioUnderflows} · Late ${s.audioLatePackets} · Dropped ${s.audioDroppedFrames} · Silent ${s.audioSilentFrames}",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
                OpalText(text=if(isZh)"丢弃帧 ${s.droppedFrames} · FEC 报告 ${s.fecReports} · ${if(s.audioCaptureActive)"音频采集" else "静音降级"}"
                    else "Dropped ${s.droppedFrames} · FEC reports ${s.fecReports} · ${if(s.audioCaptureActive)"Audio capture" else "Silent fallback"}",
                    fontSize=11.sp,color=OpalPalette.TextMuted)
            }
            OpalText(text=if(isZh)"在 Moonlight 添加此 IP，选择 OpalDesk DeX。首次连接时，将客户端显示的四位 PIN 输入手机。"
                else "Add this IP in Moonlight and select OpalDesk DeX. Enter the client's four-digit PIN on the phone.",
                fontSize=11.sp,color=OpalPalette.TextMuted)
            if(!state.discovered)OpalText(text=if(isZh)"自动发现尚未就绪，可手动添加 IP。" else "Discovery unavailable; add IP manually.",
                fontSize=11.sp,color=OpalPalette.TextMuted)
            OpalText(text=if(isZh)"内测：分辨率和编码取决于设备能力。音视频及控制消息加密；仅在可信网络使用。"
                else "Preview: resolution and codec depend on device capabilities. Encrypted video, audio and control; use trusted LANs.",
                fontSize=11.sp,color=OpalPalette.TextMuted)
            if(state.active&&onPhone)OpalButton(label=if(isZh)"断开会话" else "Disconnect",enabled=!busy,compact=true,filled=false,onClick={command(5)})
            state.pending?.let{request->
                var pin by remember(request.id){mutableStateOf("")}
                OpalText(text=if(isZh)"配对请求 · ${request.peer}" else "Pairing request · ${request.peer}",fontSize=13.sp)
                OpalText(text=request.fingerprint.take(16),fontSize=11.sp,color=OpalPalette.TextMuted)
                if(onPhone){
                    OpalTextInput(value=pin,onValueChange={pin=it.filter{c->c in '0'..'9'}.take(4)},
                        placeholder=if(isZh)"输入 Moonlight 显示的 4 位 PIN" else "Moonlight 4-digit PIN",
                        modifier=Modifier.fillMaxWidth(),password=true)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OpalButton(label=if(isZh)"拒绝" else "Reject",compact=true,filled=false,enabled=!busy,
                            onClick={pin="";command(4,request.id)})
                        OpalButton(label=if(isZh)"配对并信任" else "Pair & trust",compact=true,enabled=pin.length==4&&!busy,
                            onClick={val code=pin;pin="";command(3,request.id,code)})
                    }
                }
            }
            if(state.pins.isNotEmpty()){
                OpalText(text=if(isZh)"已信任设备" else "Trusted clients",fontSize=12.sp,color=OpalPalette.TextSecondary)
                state.pins.forEach{fingerprint->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        OpalText(text=fingerprint.take(16),fontSize=12.sp)
                        if(onPhone)OpalButton(label=if(isZh)"撤销信任" else "Revoke",compact=true,filled=false,
                            enabled=!busy,onClick={command(6,fingerprint)})
                    }
                }
            }
        }
    }
}
