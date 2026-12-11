package io.github.lengsukq.opaldesk.extensions.ipv6;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.DdnsProviderExtension;
import org.json.JSONObject;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Provider protocol only; transport, scheduling, credential storage and lifecycle stay in Helper. */
public final class DdnsProviderImpl implements DdnsProviderExtension {
    @Override public int apiVersion() { return 1; }
    @Override public void update(Config c, String address, Transport transport) throws Exception {
        switch (c.provider) {
            case "CLOUDFLARE": cloudflare(c,address,transport); break;
            case "ALIYUN": aliyun(c,address,transport); break;
            case "DNSPOD": dnspod(c,address,transport); break;
            case "DUCKDNS": duckdns(c,address,transport); break;
            default: throw new Failure("INVALID_CONFIG");
        }
    }
    private static String hostname(String raw) { return raw.trim().replaceFirst("\\.+$","").toLowerCase(Locale.ROOT); }
    private static String recordName(String zone,String rr) { return hostname("@".equals(rr)?zone:rr+"."+zone); }
    private static boolean sameAddress(String a,String b) {
        if (!a.contains(":") || !a.matches("[0-9a-fA-F:]+")) return false;
        try {
            InetAddress x=InetAddress.getByName(a), y=InetAddress.getByName(b);
            return x instanceof Inet6Address && x.equals(y);
        } catch (Exception e) { return false; }
    }
    private static void checkRecord(String type,String name,String expected) throws Failure {
        if (!"AAAA".equals(type) || !expected.equals(name)) throw new Failure("RECORD_MISMATCH");
    }
    private static JSONObject cf(Transport t,String method,String url,Map<String,String> headers,String body) throws Exception {
        JSONObject r=new JSONObject(t.execute(new Request(method,url,headers,body)));
        if (!r.optBoolean("success")) throw new Failure("API_REJECTED");
        return r.getJSONObject("result");
    }
    private static void cloudflare(Config c,String address,Transport t) throws Exception {
        String url="https://api.cloudflare.com/client/v4/zones/"+c.zone+"/dns_records/"+c.recordId;
        var headers=Map.of("Authorization","Bearer "+c.secret,"Content-Type","application/json");
        var record=cf(t,"GET",url,headers,null);
        if (!c.recordId.equalsIgnoreCase(record.getString("id"))) throw new Failure("RECORD_MISMATCH");
        checkRecord(record.getString("type"),hostname(record.getString("name")),c.hostname);
        if (record.getBoolean("proxied")) throw new Failure("PROXIED");
        if (sameAddress(record.getString("content"),address)) return;
        var updated=cf(t,"PATCH",url,headers,new JSONObject().put("content",address).toString());
        checkRecord(updated.getString("type"),hostname(updated.getString("name")),c.hostname);
        if (updated.getBoolean("proxied") || !sameAddress(updated.getString("content"),address))
            throw new Failure("API_REJECTED");
    }
    private static JSONObject ali(Transport t, Config c,String action,Map<String,String> params) throws Exception {
        String body=DdnsSignatures.aliForm(action,params,c.accessId,c.secret,
                Instant.now().truncatedTo(ChronoUnit.SECONDS),UUID.randomUUID().toString());
        var result=new JSONObject(t.execute(new Request("POST","https://alidns.aliyuncs.com/",
                Map.of("Content-Type","application/x-www-form-urlencoded"),body)));
        if (result.has("Code") || !result.has("RequestId")) throw new Failure("API_REJECTED");
        return result;
    }
    private static void aliyun(Config c,String address,Transport t) throws Exception {
        var record=ali(t,c,"DescribeDomainRecordInfo",Map.of("RecordId",c.recordId));
        if (!c.recordId.equals(record.getString("RecordId"))) throw new Failure("RECORD_MISMATCH");
        String rr=record.getString("RR");
        checkRecord(record.getString("Type"),recordName(record.getString("DomainName"),rr),c.hostname);
        if (!"Enable".equals(record.getString("Status")) || record.optBoolean("Locked")) throw new Failure("DISABLED_RECORD");
        if (sameAddress(record.getString("Value"),address)) return;
        var result=ali(t,c,"UpdateDomainRecord",Map.of("RecordId",c.recordId,"RR",rr,"Type","AAAA",
                "Value",address,"TTL",Integer.toString(record.getInt("TTL")),"Line",record.getString("Line")));
        if (!c.recordId.equals(result.getString("RecordId"))) throw new Failure("API_REJECTED");
    }
    private static JSONObject dns(Transport t,Config c,String action,JSONObject payload) throws Exception {
        String body=payload.toString();
        var headers=DdnsSignatures.tencentHeaders(action,body,c.accessId,c.secret,Instant.now().getEpochSecond());
        var result=new JSONObject(t.execute(new Request("POST","https://dnspod.tencentcloudapi.com/",headers,body))).getJSONObject("Response");
        if (result.has("Error") || !result.has("RequestId")) throw new Failure("API_REJECTED");
        return result;
    }
    private static JSONObject identity(Config c) throws Exception {
        return new JSONObject().put("Domain",c.zone).put("RecordId",Long.parseLong(c.recordId));
    }
    private static void dnspod(Config c,String address,Transport t) throws Exception {
        var record=dns(t,c,"DescribeRecord",identity(c)).getJSONObject("RecordInfo");
        if (record.getLong("Id")!=Long.parseLong(c.recordId)) throw new Failure("RECORD_MISMATCH");
        String rr=record.getString("SubDomain");
        checkRecord(record.getString("RecordType"),recordName(c.zone,rr),c.hostname);
        if (record.getInt("Enabled")!=1) throw new Failure("DISABLED_RECORD");
        if (sameAddress(record.getString("Value"),address)) return;
        var payload=identity(c).put("SubDomain",rr).put("RecordType","AAAA").put("RecordLine",record.getString("RecordLine"))
                .put("Value",address).put("TTL",record.getInt("TTL")).put("Status","ENABLE");
        if (!record.isNull("RecordLineId")) payload.put("RecordLineId",record.getString("RecordLineId"));
        if (!record.isNull("Weight")) payload.put("Weight",record.getInt("Weight"));
        if (dns(t,c,"ModifyRecord",payload).getLong("RecordId")!=Long.parseLong(c.recordId)) throw new Failure("API_REJECTED");
    }
    private static void duckdns(Config c,String address,Transport t) throws Exception {
        String query=DdnsSignatures.query(Map.of("domains",c.hostname.substring(0,c.hostname.length()-".duckdns.org".length()),
                "token",c.secret,"ipv6",address,"verbose","true"));
        String[] lines=t.execute(new Request("GET","https://www.duckdns.org/update?"+query,Map.of(),null)).trim().split("\\r?\\n",-1);
        if (lines.length<4 || !"OK".equals(lines[0].trim()) || !sameAddress(lines[2].trim(),address))
            throw new Failure("API_REJECTED");
    }
}
