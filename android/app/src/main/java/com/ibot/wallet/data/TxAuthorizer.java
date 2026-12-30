package com.ibot.wallet.data;

import android.annotation.TargetApi;
import android.app.KeyguardManager;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.spec.ECGenParameterSpec;

/**
 * Phase 3 per-transaction authorization.
 *
 * A non-exportable EC P-256 key in Android Keystore requires a fresh biometric
 * authentication for every Signature operation (auth validity 0 seconds). The
 * wallet must obtain a Keystore signature over the exact transfer challenge
 * before the Ed25519 transfer signature is produced. If a device has no strong
 * biometric enrolled (or runs below Android 11), the UI falls back to an explicit
 * app PIN confirmation and this class reports that Keystore auth is unavailable.
 */
public final class TxAuthorizer {
    public static final String ALIAS = "ibot_tx_auth_v1";
    public static final String AUTH_DOMAIN = "IBOT-TX-AUTH-V1\n";
    private static final String KEYSTORE = "AndroidKeyStore";

    private TxAuthorizer() {
    }

    public static boolean biometricReady(Context context) {
        if (Build.VERSION.SDK_INT < 30) {
            return false;
        }
        return biometricReady30(context);
    }

    @TargetApi(30)
    private static boolean biometricReady30(Context context) {
        try {
            KeyguardManager km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null || !km.isDeviceSecure()) {
                return false;
            }
            BiometricManager bm = context.getSystemService(BiometricManager.class);
            return bm != null && bm.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    public static final class Session {
        private final Signature signature;
        private final PublicKey publicKey;

        Session(Signature signature, PublicKey publicKey) {
            this.signature = signature;
            this.publicKey = publicKey;
        }

        public Signature signature() {
            return signature;
        }

        /**
         * Signs the challenge with the biometric-bound Keystore key and verifies
         * the result locally. Must be called after BiometricPrompt succeeds.
         */
        public byte[] signAndVerify(byte[] challenge) throws Exception {
            try {
                signature.update(challenge);
                byte[] sigBytes = signature.sign();
                Signature verifier = Signature.getInstance("SHA256withECDSA");
                verifier.initVerify(publicKey);
                verifier.update(challenge);
                if (!verifier.verify(sigBytes)) {
                    throw new SecurityException("Keystore authorization signature did not verify");
                }
                return sigBytes;
            } catch (Exception e) {
                if (isPermanentInvalidation(e)) {
                    deleteKey();
                }
                throw e;
            }
        }
    }

    /** Creates or reuses the biometric-bound key and initializes a signature. */
    public static Session prepare() throws Exception {
        KeyPair kp;
        Signature sig;
        try {
            kp = ensureKey();
            sig = Signature.getInstance("SHA256withECDSA");
            sig.initSign(kp.getPrivate());
        } catch (Exception e) {
            if (!isPermanentInvalidation(e)) {
                throw e;
            }
            deleteKey();
            kp = ensureKey();
            sig = Signature.getInstance("SHA256withECDSA");
            sig.initSign(kp.getPrivate());
        }
        return new Session(sig, kp.getPublic());
    }

    private static KeyPair ensureKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE);
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            try {
                java.security.Key key = ks.getKey(ALIAS, null);
                Certificate cert = ks.getCertificate(ALIAS);
                if (key instanceof PrivateKey && cert != null) {
                    return new KeyPair(cert.getPublicKey(), (PrivateKey) key);
                }
            } catch (Exception ignored) {
                // Missing, invalidated or unreadable key: drop it and create fresh below.
            }
            try {
                ks.deleteEntry(ALIAS);
            } catch (Exception ignored) {
            }
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC, KEYSTORE);
        KeyGenParameterSpec.Builder builder = new KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true);
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
        } else {
            builder.setUserAuthenticationValidityDurationSeconds(-1);
        }
        generator.initialize(builder.build());
        return generator.generateKeyPair();
    }

    private static boolean isPermanentInvalidation(Throwable error) {
        Throwable t = error;
        while (t != null) {
            if (t instanceof KeyPermanentlyInvalidatedException) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null && msg.toLowerCase(java.util.Locale.US).contains("permanently invalidated")) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }

    public static synchronized void deleteKey() {
        try {
            KeyStore ks = KeyStore.getInstance(KEYSTORE);
            ks.load(null);
            if (ks.containsAlias(ALIAS)) {
                ks.deleteEntry(ALIAS);
            }
        } catch (Exception ignored) {
        }
    }

    public static String keySecuritySummary() {
        try {
            KeyStore ks = KeyStore.getInstance(KEYSTORE);
            ks.load(null);
            if (!ks.containsAlias(ALIAS)) {
                return "Biometric authorization key not created yet\n"
                        + "Created on the first send that uses device biometrics";
            }
            java.security.Key key = ks.getKey(ALIAS, null);
            if (key == null) {
                return "Biometric authorization key unavailable";
            }
            String label = "Software-backed";
            try {
                java.security.KeyFactory factory = java.security.KeyFactory.getInstance(
                        key.getAlgorithm(), KEYSTORE);
                KeyInfo info = factory.getKeySpec(key, KeyInfo.class);
                if (Build.VERSION.SDK_INT >= 31) {
                    int level = info.getSecurityLevel();
                    if (level == KeyProperties.SECURITY_LEVEL_STRONGBOX) {
                        label = "Hardware-backed · StrongBox";
                    } else if (level == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT) {
                        label = "Hardware-backed · TEE";
                    } else {
                        label = "Software-backed";
                    }
                }
            } catch (Exception ignored) {
            }
            return label + "\nPer-transaction key: EC P-256 · SHA256withECDSA"
                    + "\nBiometric required for every use (0 s auth validity)"
                    + "\nAlias " + ALIAS;
        } catch (Exception e) {
            return "Biometric authorization key unavailable: " + e.getClass().getSimpleName();
        }
    }
}
