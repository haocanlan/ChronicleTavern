package com.chronicle.tavern.service;

import com.chronicle.tavern.config.TavernProperties;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class CryptoService {

    private static final String VERSION_PREFIX = "v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int MIN_MASTER_KEY_LENGTH = 16;

    private final SecretKeySpec secretKeySpec;
    private final SecureRandom secureRandom = new SecureRandom();

    public CryptoService(TavernProperties properties) {
        String masterKey = properties.getCrypto() != null ? properties.getCrypto().getMasterKey() : null;
        if (masterKey == null || masterKey.isBlank() || masterKey.trim().length() < MIN_MASTER_KEY_LENGTH) {
            throw new IllegalStateException("tavern.crypto.master-key 未配置或长度不足 16 位");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] keyBytes = digest.digest(masterKey.getBytes(StandardCharsets.UTF_8));
            this.secretKeySpec = new SecretKeySpec(keyBytes, "AES");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法初始化 AES-GCM 密钥摘要算法", ex);
        }
    }

    public String encrypt(String plaintext) {
        if (plaintext == null) {
            throw new IllegalArgumentException("待加密内容不能为空");
        }
        try {
            byte[] iv = new byte[IV_LENGTH_BYTES];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKeySpec, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            return VERSION_PREFIX + ":"
                    + Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(encrypted);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("API Key 加密失败", ex);
        }
    }

    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.isBlank()) {
            throw new IllegalStateException("密文为空，无法解密");
        }
        String[] parts = ciphertext.split(":", -1);
        if (parts.length != 3 || !VERSION_PREFIX.equals(parts[0])) {
            throw new IllegalStateException("密文格式无效");
        }
        try {
            byte[] iv = Base64.getDecoder().decode(parts[1]);
            if (iv.length != IV_LENGTH_BYTES) {
                throw new IllegalStateException("密文 IV 长度无效");
            }
            byte[] encrypted = Base64.getDecoder().decode(parts[2]);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKeySpec, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] decrypted = cipher.doFinal(encrypted);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("API Key 解密失败或密文已损坏", ex);
        }
    }

    public String maskApiKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String k = rawKey.trim();
        if (k.length() >= 10) {
            return k.substring(0, 4) + "****" + k.substring(k.length() - 4);
        }
        if (k.length() >= 5) {
            return k.substring(0, 2) + "****" + k.substring(k.length() - 2);
        }
        return "****";
    }
}
