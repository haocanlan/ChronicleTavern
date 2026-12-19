package com.chronicle.tavern.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "tavern")
public class TavernProperties {

    private Jwt jwt = new Jwt();
    private Storage storage = new Storage();
    private Cors cors = new Cors();
    private Crypto crypto = new Crypto();
    private Llm llm = new Llm();
    private Chat chat = new Chat();

    public Jwt getJwt() {
        return jwt;
    }

    public void setJwt(Jwt jwt) {
        this.jwt = jwt;
    }

    public Storage getStorage() {
        return storage;
    }

    public void setStorage(Storage storage) {
        this.storage = storage;
    }

    public Cors getCors() {
        return cors;
    }

    public void setCors(Cors cors) {
        this.cors = cors;
    }

    public Crypto getCrypto() {
        return crypto;
    }

    public void setCrypto(Crypto crypto) {
        this.crypto = crypto;
    }

    public Llm getLlm() {
        return llm;
    }

    public void setLlm(Llm llm) {
        this.llm = llm;
    }

    public Chat getChat() {
        return chat;
    }

    public void setChat(Chat chat) {
        this.chat = chat;
    }

    public static class Jwt {
        private String secret;
        private long expirationSeconds = 604800;

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public long getExpirationSeconds() {
            return expirationSeconds;
        }

        public void setExpirationSeconds(long expirationSeconds) {
            this.expirationSeconds = expirationSeconds;
        }
    }

    public static class Storage {
        private String uploadDir = "./uploads";
        private String urlPrefix = "/uploads";

        public String getUploadDir() {
            return uploadDir;
        }

        public void setUploadDir(String uploadDir) {
            this.uploadDir = uploadDir;
        }

        public String getUrlPrefix() {
            return urlPrefix;
        }

        public void setUrlPrefix(String urlPrefix) {
            this.urlPrefix = urlPrefix;
        }
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173", "http://127.0.0.1:5173"));

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }
    }

    public static class Crypto {
        private String masterKey;

        public String getMasterKey() {
            return masterKey;
        }

        public void setMasterKey(String masterKey) {
            this.masterKey = masterKey;
        }
    }

    public static class Llm {
        private long connectTimeoutMs = 5000;
        private long readTimeoutMs = 30000;
        private long probeTimeoutMs = 8000;
        private long mockChunkDelayMs = 20;

        public long getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(long connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public long getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(long readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }

        public long getProbeTimeoutMs() {
            return probeTimeoutMs;
        }

        public void setProbeTimeoutMs(long probeTimeoutMs) {
            this.probeTimeoutMs = probeTimeoutMs;
        }

        public long getMockChunkDelayMs() {
            return mockChunkDelayMs;
        }

        public void setMockChunkDelayMs(long mockChunkDelayMs) {
            this.mockChunkDelayMs = mockChunkDelayMs;
        }
    }

    public static class Chat {
        private int contextTokenBudget = 4096;
        private int reservedOutputTokens = 512;
        private int keywordScanDepth = 6;

        public int getContextTokenBudget() {
            return contextTokenBudget;
        }

        public void setContextTokenBudget(int contextTokenBudget) {
            this.contextTokenBudget = contextTokenBudget;
        }

        public int getReservedOutputTokens() {
            return reservedOutputTokens;
        }

        public void setReservedOutputTokens(int reservedOutputTokens) {
            this.reservedOutputTokens = reservedOutputTokens;
        }

        public int getKeywordScanDepth() {
            return keywordScanDepth;
        }

        public void setKeywordScanDepth(int keywordScanDepth) {
            this.keywordScanDepth = keywordScanDepth;
        }
    }
}
