package com.omersusin.geckorium.core;

import android.annotation.SuppressLint;
import android.system.Os;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Opens one preference that a Firefox browser sealed with Android Keystore.
 *
 * <p>Firefox Nightly keeps its account and its password key this way. A Keystore
 * key belongs to a Linux user id and cannot be copied, so the sealed value is
 * useless in any other browser. This class does not take the key. {@code
 * work.sh unseal} starts it with {@code app_process} as root, it switches to the
 * user id of the browser and lets the Keystore do the work, exactly as the
 * browser would.
 *
 * <p>Input (stdin): the value from the XML file. Mozilla's
 * {@code SecureAbove22Preferences} writes URL-safe Base64 without padding of
 * {@code 0x02 | 12 bytes nonce | AES-GCM ciphertext and tag}. The alias of the
 * key is the package name. Output (stdout): the plain value and nothing else.
 * Everything for people goes to stderr, without the value.
 *
 * <p>Java, not Kotlin: nothing but the framework has to be loaded.
 */
public final class KeystoreBridge {

    private static final int VERSION = 0x02;
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String CIPHER = "AES/GCM/NoPadding";

    private KeystoreBridge() {
    }

    public static void main(String[] args) {
        int uid = -1;
        String alias = "";
        boolean switchUser = true;
        for (int i = 0; i < args.length; i++) {
            if ("--uid".equals(args[i]) && i + 1 < args.length) {
                uid = Integer.parseInt(args[++i]);
            } else if ("--alias".equals(args[i]) && i + 1 < args.length) {
                alias = args[++i];
            } else if ("--no-drop".equals(args[i])) {
                // su already switched to the user of the browser.
                switchUser = false;
            }
        }
        if (uid <= 0) {
            fail("usage: KeystoreBridge --uid UID --alias ALIAS (sealed value on stdin)", 3);
        }
        // Anything that the framework prints must not end up in the result.
        PrintStream result = System.out;
        System.setOut(System.err);
        try {
            byte[] sealed = decode(readAll(System.in));
            installKeystoreProvider();
            if (switchUser && Os.getuid() != uid) {
                switchTo(uid);
            }
            byte[] plain = open(sealed, alias);
            if (plain == null) {
                fail("no key of this browser opens the value", 2);
            }
            result.write(plain, 0, plain.length);
            result.flush();
            if (result.checkError()) {
                fail("the result could not be written", 2);
            }
        } catch (Throwable t) {
            fail(describe(t), 2);
        }
        // app_process waits for daemon threads of the framework otherwise.
        System.exit(0);
    }

    private static byte[] decode(byte[] input) {
        String text = new String(input, StandardCharsets.UTF_8).trim();
        byte[] sealed = Base64.decode(text, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        if (sealed.length <= 1 + NONCE_LENGTH || sealed[0] != VERSION) {
            throw new IllegalArgumentException("unknown format, " + sealed.length + " bytes");
        }
        return sealed;
    }

    /** Apps get this provider from zygote. A bare app_process has to ask for it. */
    @SuppressLint({"BlockedPrivateApi", "PrivateApi"})
    private static void installKeystoreProvider() {
        try {
            Method install = Class.forName("android.security.keystore2.AndroidKeyStoreProvider")
                    .getDeclaredMethod("install");
            install.setAccessible(true);
            install.invoke(null);
            return;
        } catch (Throwable t) {
            log("keystore2 provider: " + describe(t));
        }
        try {
            // Before Android 12.
            Object provider = Class.forName("android.security.keystore.AndroidKeyStoreProvider")
                    .getDeclaredConstructor().newInstance();
            Security.addProvider((Provider) provider);
        } catch (Throwable t) {
            log("keystore provider: " + describe(t));
        }
    }

    private static void switchTo(int uid) throws Exception {
        try {
            // First the group: after setuid the process may not change it any more.
            Os.setgid(uid);
        } catch (Exception e) {
            // The Keystore only looks at the user id.
            log("setgid: " + describe(e));
        }
        Os.setuid(uid);
    }

    private static byte[] open(byte[] sealed, String preferredAlias) throws Exception {
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        Set<String> aliases = new LinkedHashSet<>();
        if (!preferredAlias.isEmpty()) {
            aliases.add(preferredAlias);
        }
        // Forks that changed their package name can have kept the old alias.
        aliases.addAll(Collections.list(store.aliases()));
        log("keys: " + aliases.size());

        GCMParameterSpec nonce = new GCMParameterSpec(TAG_BITS, sealed, 1, NONCE_LENGTH);
        for (String alias : aliases) {
            // Without the first provider a bare app_process can pick Conscrypt,
            // which reports BadPaddingException for keys it cannot read.
            for (String provider : new String[]{"AndroidKeyStoreBCWorkaround", null}) {
                try {
                    Key key = store.getKey(alias, null);
                    if (!(key instanceof SecretKey)) {
                        break;
                    }
                    // The tag makes a wrong key fail, so a result is the right one.
                    return decrypt(key, nonce, sealed, provider);
                } catch (GeneralSecurityException e) {
                    log("key " + alias + " with " + provider + ": " + describe(e));
                }
            }
        }
        return null;
    }

    private static byte[] decrypt(Key key, GCMParameterSpec nonce, byte[] sealed, String provider)
            throws GeneralSecurityException {
        Cipher cipher = provider == null ? Cipher.getInstance(CIPHER) : Cipher.getInstance(CIPHER, provider);
        cipher.init(Cipher.DECRYPT_MODE, key, nonce);
        int start = 1 + NONCE_LENGTH;
        return cipher.doFinal(sealed, start, sealed.length - start);
    }

    private static byte[] readAll(InputStream input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static String describe(Throwable t) {
        Throwable cause = t.getCause() == null ? t : t.getCause();
        return cause.getClass().getSimpleName() + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
    }

    private static void log(String message) {
        System.err.println("bridge: " + message);
    }

    private static void fail(String message, int code) {
        log(message);
        System.exit(code);
    }
}
