// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app;

import android.os.Bundle;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The side of the game, written only from docs/game.md and without any code of the app, to check
 * that the document is enough. In Java, because the test app that runs on its own has no Kotlin.
 */
public class FakeGame {
    /** How it calls the provider of Urdimbre. */
    public interface Door { Bundle call(String method, Bundle extras); }

    private final Door door;
    private byte[] fromUrdimbre;
    private byte[] toUrdimbre;

    public FakeGame(Door door) { this.door = door; }

    /** To go on after the game has been closed. A real game keeps them encrypted, as the document says. */
    public String keys() { return new BigInteger(1, join(new byte[] {1}, fromUrdimbre, toUrdimbre)).toString(16); }

    public void useKeys(String keys) {
        byte[] both = new BigInteger(keys, 16).toByteArray();
        fromUrdimbre = Arrays.copyOfRange(both, 1, 33);
        toUrdimbre = Arrays.copyOfRange(both, 33, 65);
    }

    /** Asks to connect. Gives the code to show, or the error of Urdimbre. */
    public String pair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair = generator.generateKeyPair();
        byte[] key = pair.getPublic().getEncoded();
        byte[] nonce = random();
        byte[] commitment = sha256(text("urdimbre game 1 commitment"), key, nonce);

        Bundle start = extras();
        start.putByteArray("commitment", commitment);
        Bundle answer = door.call("pair_start", start);
        if (answer.getString("error") != null) return answer.getString("error");
        byte[] theirKey = answer.getByteArray("key");
        byte[] theirNonce = answer.getByteArray("nonce");

        Bundle finish = extras();
        finish.putByteArray("key", key);
        finish.putByteArray("nonce", nonce);
        answer = door.call("pair_finish", finish);
        if (answer.getString("error") != null) return answer.getString("error");

        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(pair.getPrivate());
        agreement.doPhase(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(theirKey)), true);
        byte[] transcript = sha256(commitment, key, nonce, theirKey, theirNonce);
        byte[] secret = hmac(transcript, agreement.generateSecret());
        fromUrdimbre = hmac(secret, join(text("urdimbre game 1 to game"), new byte[] {1}));
        toUrdimbre = hmac(secret, join(text("urdimbre game 1 to urdimbre"), new byte[] {1}));
        BigInteger number = new BigInteger(1, Arrays.copyOf(sha256(text("urdimbre game 1 code"), transcript), 8));
        return String.format("%06d", number.mod(BigInteger.valueOf(1000000)).intValue());
    }

    public String status() {
        Bundle answer = door.call("pair_status", extras());
        return answer.getString("error") != null ? answer.getString("error") : answer.getString("state");
    }

    /** The JSON of the last days, or the error of Urdimbre. */
    public String days(int days) throws GeneralSecurityException {
        byte[] request = random();
        Bundle extras = extras();
        extras.putInt("days", days);
        extras.putByteArray("request", request);
        Bundle answer = door.call("days", extras);
        if (answer.getString("error") != null) return answer.getString("error");
        byte[] data = answer.getByteArray("data");
        return new String(cipher(Cipher.DECRYPT_MODE, fromUrdimbre, Arrays.copyOf(data, 12), "days", request).doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
    }

    /** What its own provider answers to "state". */
    public Bundle state(Bundle extras, String json) throws GeneralSecurityException {
        byte[] iv = Arrays.copyOf(random(), 12);
        Bundle answer = extras();
        answer.putByteArray("data", join(iv, cipher(Cipher.ENCRYPT_MODE, toUrdimbre, iv, "state", extras.getByteArray("request")).doFinal(text(json))));
        return answer;
    }

    private static Bundle extras() {
        Bundle bundle = new Bundle();
        bundle.putInt("version", 1);
        return bundle;
    }

    private static Cipher cipher(int mode, byte[] key, byte[] iv, String what, byte[] request) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(join(text("urdimbre game 1 " + what), request));
        return cipher;
    }

    private static byte[] random() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static byte[] text(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }

    private static byte[] sha256(byte[]... parts) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(join(parts));
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }
}
