package io.github.lengsukq.opaldesk

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import org.json.JSONObject

internal data class MoonlightPairing(val id:String,val peer:String,val fingerprint:String)
internal data class MoonlightStats(val avgFps:Double,val wireKbps:Double,val encoderKbps:Int,
    val droppedFrames:Long,val fecReports:Long,val audioCaptureActive:Boolean,
    val width:Int=0,val height:Int=0,val fps:Int=0,
    val audioBufferedMs:Int=0,val audioUnderflows:Long=0,val audioLatePackets:Long=0,
    val audioDroppedFrames:Long=0,val audioSilentFrames:Long=0,
    val dpi:Int=0,val audioPacketsPerSecond:Double=0.0,
    val audioMaxSendGapMs:Long=0,val audioMaxEncodeMs:Long=0,
    val audioEncodedBufferedMs:Long=0,val audioEncoderStarvations:Long=0,
    val audioClockCorrectedSamples:Long=0,val audioGapsOver10Ms:Long=0,
    val audioGapsOver20Ms:Long=0,val audioGapsOver40Ms:Long=0,
    val audioBackend:String="",val wifiLatencyLockHeld:Boolean=false,
    val audioCaptureClockObservations:Long=0,val audioCaptureClockPpm:Long=0,
    val audioCaptureMaxUs:Long=0,val audioWireMaxUs:Long=0,val audioQueueMaxUs:Long=0,
    val audioEncodeAvgUs:Long=0,val audioWireAvgUs:Long=0)
internal data class MoonlightHostState(
    val available:Boolean=false,
    val enabled:Boolean=false,
    val active:Boolean=false,
    val playing:Boolean=false,
    val address:String="",
    val discovered:Boolean=false,
    val pending:MoonlightPairing?=null,
    val pins:List<String> = emptyList(),
    val stats:MoonlightStats?=null,
)

internal fun BridgeClient.readMoonlightHostState():MoonlightHostState {
    val svc=getService()?:return MoonlightHostState()
    val raw=transact(svc,BridgeProtocol.Tx.GET_GAMESTREAM_STATE,false,{}){it.readString().orEmpty()}
        ?:return MoonlightHostState()
    return runCatching {
        val obj=JSONObject(raw)
        val pending=obj.optJSONObject("pending")?.let {
            MoonlightPairing(it.getString("id"),it.getString("peer"),it.getString("fingerprint"))
        }
        val pins=obj.optJSONArray("pins")
        MoonlightHostState(obj.optBoolean("available"),obj.optBoolean("enabled"),obj.optBoolean("active"),
            obj.optBoolean("playing"),obj.optString("address"),obj.optBoolean("discovered"),pending,
            if(pins==null)emptyList() else (0 until pins.length()).map{pins.getString(it)},
            obj.optJSONObject("stats")?.takeIf{it.has("elapsedMs")}?.let{
                MoonlightStats(it.optDouble("avgFps",0.0),it.optDouble("wireKbps",0.0),
                    it.optInt("encoderKbps"),it.optLong("droppedFrames"),it.optLong("fecReports"),
                    it.optBoolean("audioCaptureActive"),it.optInt("width"),it.optInt("height"),it.optInt("fps"),
                    it.optInt("audioBufferedMs"),it.optLong("audioUnderflows"),it.optLong("audioLatePackets"),
                    it.optLong("audioDroppedFrames"),it.optLong("audioSilentFrames"),it.optInt("dpi"),
                    it.optDouble("audioPacketsPerSecond",0.0),it.optLong("audioMaxSendGapMs"),it.optLong("audioMaxEncodeMs"),
                    it.optLong("audioEncodedBufferedMs"),it.optLong("audioEncoderStarvations"),
                    it.optLong("audioClockCorrectedSamples"),it.optLong("audioGapsOver10Ms"),
                    it.optLong("audioGapsOver20Ms"),it.optLong("audioGapsOver40Ms"),
                    it.optString("audioBackend"),it.optBoolean("wifiLatencyLockHeld"),
                    it.optLong("audioCaptureClockObservations"),it.optLong("audioCaptureClockPpm"),
                    it.optLong("audioCaptureMaxUs"),it.optLong("audioWireMaxUs"),it.optLong("audioQueueMaxUs"),
                    it.optLong("audioEncodeAvgUs"),it.optLong("audioWireAvgUs"))
            })
    }.getOrDefault(MoonlightHostState())
}

internal fun BridgeClient.moonlightCommand(op:Int,id:String="",pin:String=""):String {
    val svc=getService()?:return "unavailable"
    val result=transact(svc,BridgeProtocol.Tx.GAMESTREAM_COMMAND,false,{
        it.writeInt(op);it.writeString(id);it.writeString(pin)
    }){it.readString().orEmpty()}?:"unavailable"
    val remote=refreshRemoteStatus()
    io.github.lengsukq.opaldesk.cast.OpalPeerCastMutex.syncDaemonSendingState(remote.blocksPeerReceiving,
        if(remote.moonlightEnabled||remote.moonlightActive)"Moonlight" else remote.peerName)
    return result
}
