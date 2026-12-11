package io.github.lengsukq.opaldesk.net;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import javax.crypto.Cipher;

/** App-private, persistent RSA host identity. The peer must approve its ADB fingerprint. */
public final class UsbAdbIdentity {
    private static final byte[] SHA1_DIGEST_INFO_PREFIX = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };
    private final RSAPrivateCrtKey key;

    private UsbAdbIdentity(RSAPrivateCrtKey key) {
        this.key = key;
    }

    public static synchronized UsbAdbIdentity load(Context context) throws IOException, GeneralSecurityException {
        // No backup/sync of ADB credentials to other devices.
        AtomicFile file = new AtomicFile(new File(context.getNoBackupFilesDir(), "usb_adb_host.pk8"));
        RSAPrivateCrtKey key;
        if (file.getBaseFile().exists()) {
            key = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(file.readFully()));
        } else {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            key = (RSAPrivateCrtKey) generator.generateKeyPair().getPrivate();
            FileOutputStream stream = file.startWrite();
            try {
                stream.write(key.getEncoded());
                file.finishWrite(stream);
            } catch (IOException | RuntimeException e) {
                file.failWrite(stream);
                throw e;
            }
        }
        if (key.getModulus().bitLength() != 2048) throw new GeneralSecurityException("Invalid ADB host key");
        return new UsbAdbIdentity(key);
    }

    public byte[] signToken(byte[] token) throws GeneralSecurityException {
        if (token.length != 20) throw new GeneralSecurityException("Invalid ADB authentication token");
        byte[] digestInfo = ByteBuffer.allocate(SHA1_DIGEST_INFO_PREFIX.length + token.length)
                .put(SHA1_DIGEST_INFO_PREFIX).put(token).array();
        // AUTH tokens are already SHA-1 digests; SHA1withRSA would hash them again.
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        return cipher.doFinal(digestInfo);
    }

    public byte[] publicKeyPayload() {
        BigInteger n = key.getModulus();
        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        int n0inv = n.mod(two32).modInverse(two32).negate().intValue();
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(n0inv);
        putLittleEndian(b, n);
        putLittleEndian(b, rr);
        b.putInt(key.getPublicExponent().intValue());
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " opal@android\0")
                .getBytes(StandardCharsets.US_ASCII);
    }

    private static void putLittleEndian(ByteBuffer b, BigInteger n) {
        for (int i = 0; i < 256; i++) {
            b.put(n.byteValue());
            n = n.shiftRight(8);
        }
    }
}
