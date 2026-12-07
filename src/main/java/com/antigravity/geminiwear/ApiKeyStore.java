package com.antigravity.geminiwear;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Set;
import java.util.HashSet;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class ApiKeyStore {
    private static final String PREF_NAME = "gemini_wear_prefs";
    private static final String LEGACY_KEY = "gemini_api_key";
    private static final String ACTIVE_PROVIDER = "active_provider";
    private static final String CUSTOM_ENDPOINT = "custom_endpoint";
    private static final String KEYSTORE_ALIAS = "geminiwear_api_keys";
    private static final int IV_BYTES = 12;

    static AiProvider getProvider(Context context) {
        try {
            return AiProvider.valueOf(prefs(context).getString(ACTIVE_PROVIDER, AiProvider.GEMINI.name()));
        } catch (IllegalArgumentException e) {
            return AiProvider.GEMINI;
        }
    }

    static String getModel(Context context, AiProvider provider) {
        return provider == AiProvider.GEMINI ? ModelConfig.getEffectiveModel(context)
                : prefs(context).getString("model_" + provider.name(), provider.defaultModel);
    }

    static String getCustomEndpoint(Context context) {
        return prefs(context).getString(CUSTOM_ENDPOINT, "");
    }

    static Set<String> getFavorites(Context context, AiProvider provider, String endpoint) {
        return new HashSet<>(prefs(context).getStringSet(favoritesField(provider, endpoint), Set.of()));
    }

    private static String favoritesField(AiProvider provider, String endpoint) {
        return "favorite_models_" + provider.name() + (provider == AiProvider.CUSTOM ? endpoint : "");
    }

    static OpenRouterRouting getOpenRouterRouting(Context context) {
        SharedPreferences prefs = prefs(context);
        try {
            OpenRouterRouting.Mode mode = OpenRouterRouting.Mode.valueOf(prefs.getString("openrouter_route", "AUTO"));
            String endpoint = prefs.getString("openrouter_route_endpoint", "");
            if (mode == OpenRouterRouting.Mode.ENDPOINT && !OpenRouterRouting.validEndpoint(endpoint)) {
                return OpenRouterRouting.AUTO;
            }
            return new OpenRouterRouting(mode, endpoint);
        } catch (IllegalArgumentException e) {
            return OpenRouterRouting.AUTO;
        }
    }

    static ThinkingEffort getThinkingEffort(Context context, AiProvider provider) {
        String saved = prefs(context).getString("thinking_effort_" + provider.name(), ThinkingEffort.AUTO.name());
        try {
            return ThinkingEffort.valueOf(saved);
        } catch (IllegalArgumentException ignored) {
            return ThinkingEffort.AUTO;
        }
    }

    static synchronized boolean saveProvider(Context context, AiProvider provider, String model,
                                             String endpoint, String newKey, Set<String> favorites,
                                             OpenRouterRouting routing, ThinkingEffort effort) {
        SharedPreferences prefs = prefs(context);
        SharedPreferences.Editor editor = prefs.edit().putString(ACTIVE_PROVIDER, provider.name());
        if (provider != AiProvider.GEMINI) {
            editor.putString("model_" + provider.name(), model);
            editor.putString("thinking_effort_" + provider.name(), effort.name());
        }
        if (provider == AiProvider.CUSTOM) {
            if (!endpoint.equals(prefs.getString(CUSTOM_ENDPOINT, ""))) editor.remove(keyField(provider));
            editor.putString(CUSTOM_ENDPOINT, endpoint);
        }
        if (provider == AiProvider.OPENROUTER) {
            editor.putString("openrouter_route", routing.mode().name());
            editor.putString("openrouter_route_endpoint", routing.endpoint());
        }
        if (favorites != null) editor.putStringSet(favoritesField(provider, endpoint), new HashSet<>(favorites));
        try {
            if (!newKey.isEmpty()) putKey(editor, provider, newKey);
            editor.apply();
            return true;
        } catch (GeneralSecurityException | IOException e) {
            return false;
        }
    }

    static synchronized boolean setApiKey(Context context, AiProvider provider, String key) {
        if (!isValidKey(key)) return false;
        SharedPreferences.Editor editor = prefs(context).edit();
        try {
            putKey(editor, provider, key);
            editor.apply();
            return true;
        } catch (GeneralSecurityException | IOException e) {
            return false;
        }
    }

    static synchronized void removeApiKey(Context context, AiProvider provider) {
        SharedPreferences.Editor editor = prefs(context).edit().remove(keyField(provider));
        if (provider == AiProvider.GEMINI) editor.remove(LEGACY_KEY);
        editor.apply();
    }

    static synchronized String getApiKey(Context context, AiProvider provider) {
        SharedPreferences prefs = prefs(context);
        String encrypted = prefs.getString(keyField(provider), "");
        if (!encrypted.isEmpty()) {
            try {
                byte[] data = Base64.decode(encrypted, Base64.NO_WRAP);
                if (data.length <= IV_BYTES) return "";
                Cipher cipher = cipher();
                cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), new GCMParameterSpec(128, data, 0, IV_BYTES));
                cipher.updateAAD(provider.name().getBytes(StandardCharsets.UTF_8));
                return new String(cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES), StandardCharsets.UTF_8);
            } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
                return "";
            }
        }
        if (provider == AiProvider.GEMINI) {
            String legacy = prefs.getString(LEGACY_KEY, "").trim();
            if (isValidKey(legacy) && setApiKey(context, provider, legacy)) return legacy;
        }
        return "";
    }

    static boolean isValidKey(String key) {
        return key.matches("[!-~]+");
    }

    private static void putKey(SharedPreferences.Editor editor, AiProvider provider, String key)
            throws GeneralSecurityException, IOException {
        Cipher cipher = cipher();
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey());
        cipher.updateAAD(provider.name().getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(key.getBytes(StandardCharsets.UTF_8));
        byte[] data = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, data, 0, iv.length);
        System.arraycopy(ciphertext, 0, data, iv.length, ciphertext.length);
        editor.putString(keyField(provider), Base64.encodeToString(data, Base64.NO_WRAP));
        if (provider == AiProvider.GEMINI) editor.remove(LEGACY_KEY);
    }

    private static Cipher cipher() throws GeneralSecurityException {
        return Cipher.getInstance("AES/GCM/NoPadding");
    }

    private static SecretKey keystoreKey() throws GeneralSecurityException, IOException {
        KeyStore keystore = KeyStore.getInstance("AndroidKeyStore");
        keystore.load(null);
        SecretKey existing = (SecretKey) keystore.getKey(KEYSTORE_ALIAS, null);
        if (existing != null) return existing;

        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private static String keyField(AiProvider provider) {
        return "encrypted_key_" + provider.name();
    }
}
