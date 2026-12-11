package io.github.lengsukq.opaldesk.extensions.ipv6;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class DdnsSignatures {
    private DdnsSignatures() {}
    public static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
    }
    public static String query(Map<String,String> values) {
        var parts = new ArrayList<String>();
        new TreeMap<>(values).forEach((k,v) -> parts.add(encode(k) + "=" + encode(v)));
        return String.join("&",parts);
    }
    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static String hex(byte[] value) {
        var out = new StringBuilder(value.length*2);
        for (byte b : value) out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    private static String sha256(String s) throws Exception { return hex(MessageDigest.getInstance("SHA-256").digest(bytes(s))); }
    private static byte[] hmac(String algo, byte[] key, String message) throws Exception {
        Mac mac = Mac.getInstance(algo);
        mac.init(new SecretKeySpec(key,algo));
        return mac.doFinal(bytes(message));
    }
    public static String aliForm(String action, Map<String,String> params, String accessId, String secret,
            Instant now, String nonce) throws Exception {
        var all = new HashMap<>(params);
        all.putAll(Map.of("Action",action,"Version","2015-01-09","Format","JSON","AccessKeyId",accessId,
                "SignatureMethod","HMAC-SHA1","SignatureVersion","1.0","SignatureNonce",nonce,
                "Timestamp",DateTimeFormatter.ISO_INSTANT.format(now)));
        String signing = "POST&%2F&" + encode(query(all));
        all.put("Signature",Base64.getEncoder().encodeToString(hmac("HmacSHA1",bytes(secret+"&"),signing)));
        return query(all);
    }
    public static Map<String,String> tencentHeaders(String action,String payload,String accessId,String secret,
            long epochSeconds) throws Exception {
        String host="dnspod.tencentcloudapi.com", contentType="application/json; charset=utf-8";
        String date=Instant.ofEpochSecond(epochSeconds).atOffset(ZoneOffset.UTC).toLocalDate().toString();
        String signedHeaders="content-type;host;x-tc-action";
        String canonicalHeaders="content-type:"+contentType+"\nhost:"+host+"\nx-tc-action:"+action.toLowerCase(Locale.ROOT)+"\n";
        String canonical="POST\n/\n\n"+canonicalHeaders+"\n"+signedHeaders+"\n"+sha256(payload);
        String credentialScope=date+"/dnspod/tc3_request";
        String toSign="TC3-HMAC-SHA256\n"+epochSeconds+"\n"+credentialScope+"\n"+sha256(canonical);
        byte[] day=hmac("HmacSHA256",bytes("TC3"+secret),date);
        byte[] service=hmac("HmacSHA256",day,"dnspod");
        byte[] signing=hmac("HmacSHA256",service,"tc3_request");
        String signature=hex(hmac("HmacSHA256",signing,toSign));
        return Map.of("Content-Type",contentType,"X-TC-Action",action,"X-TC-Timestamp",Long.toString(epochSeconds),
                "X-TC-Version","2021-03-23","Authorization","TC3-HMAC-SHA256 Credential="+accessId+"/"+credentialScope+
                ", SignedHeaders="+signedHeaders+", Signature="+signature);
    }
}
