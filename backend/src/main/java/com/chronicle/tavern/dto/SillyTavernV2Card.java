package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SillyTavernV2Card {

    private String spec = "chara_card_v2";

    @JsonProperty("spec_version")
    private String specVersion = "2.0";

    private V2Data data;

    public String getSpec() {
        return spec;
    }

    public void setSpec(String spec) {
        this.spec = spec;
    }

    public String getSpecVersion() {
        return specVersion;
    }

    public void setSpecVersion(String specVersion) {
        this.specVersion = specVersion;
    }

    public V2Data getData() {
        return data;
    }

    public void setData(V2Data data) {
        this.data = data;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class V2Data {

        private String name;
        private String description;
        private String personality;
        private String scenario;

        @JsonProperty("first_mes")
        private String firstMes;

        @JsonProperty("mes_example")
        private String mesExample;

        @JsonProperty("creator_notes")
        private String creatorNotes = "";

        @JsonProperty("system_prompt")
        private String systemPrompt;

        @JsonProperty("post_history_instructions")
        private String postHistoryInstructions = "";

        @JsonProperty("alternate_greetings")
        private List<String> alternateGreetings = new ArrayList<>();

        private List<String> tags = new ArrayList<>();
        private String creator = "ChronicleTavern";

        @JsonProperty("character_version")
        private String characterVersion = "1.0";

        private V2Extensions extensions;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public String getPersonality() {
            return personality;
        }

        public void setPersonality(String personality) {
            this.personality = personality;
        }

        public String getScenario() {
            return scenario;
        }

        public void setScenario(String scenario) {
            this.scenario = scenario;
        }

        public String getFirstMes() {
            return firstMes;
        }

        public void setFirstMes(String firstMes) {
            this.firstMes = firstMes;
        }

        public String getMesExample() {
            return mesExample;
        }

        public void setMesExample(String mesExample) {
            this.mesExample = mesExample;
        }

        public String getCreatorNotes() {
            return creatorNotes;
        }

        public void setCreatorNotes(String creatorNotes) {
            this.creatorNotes = creatorNotes;
        }

        public String getSystemPrompt() {
            return systemPrompt;
        }

        public void setSystemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
        }

        public String getPostHistoryInstructions() {
            return postHistoryInstructions;
        }

        public void setPostHistoryInstructions(String postHistoryInstructions) {
            this.postHistoryInstructions = postHistoryInstructions;
        }

        public List<String> getAlternateGreetings() {
            return alternateGreetings;
        }

        public void setAlternateGreetings(List<String> alternateGreetings) {
            this.alternateGreetings = alternateGreetings != null ? alternateGreetings : new ArrayList<>();
        }

        public List<String> getTags() {
            return tags;
        }

        public void setTags(List<String> tags) {
            this.tags = tags != null ? tags : new ArrayList<>();
        }

        public String getCreator() {
            return creator;
        }

        public void setCreator(String creator) {
            this.creator = creator;
        }

        public String getCharacterVersion() {
            return characterVersion;
        }

        public void setCharacterVersion(String characterVersion) {
            this.characterVersion = characterVersion;
        }

        public V2Extensions getExtensions() {
            return extensions;
        }

        public void setExtensions(V2Extensions extensions) {
            this.extensions = extensions;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class V2Extensions {

        @JsonProperty("chronicle_tavern")
        private ChronicleTavernExtension chronicleTavern;

        public ChronicleTavernExtension getChronicleTavern() {
            return chronicleTavern;
        }

        public void setChronicleTavern(ChronicleTavernExtension chronicleTavern) {
            this.chronicleTavern = chronicleTavern;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ChronicleTavernExtension {

        private Integer schemaVersion = 1;
        private Map<String, String> emotionSprites;
        private RpgSchemaConfig rpgSchema;
        private Long defaultWorldbookId;

        public Integer getSchemaVersion() {
            return schemaVersion;
        }

        public void setSchemaVersion(Integer schemaVersion) {
            this.schemaVersion = schemaVersion;
        }

        public Map<String, String> getEmotionSprites() {
            return emotionSprites;
        }

        public void setEmotionSprites(Map<String, String> emotionSprites) {
            this.emotionSprites = emotionSprites;
        }

        public RpgSchemaConfig getRpgSchema() {
            return rpgSchema;
        }

        public void setRpgSchema(RpgSchemaConfig rpgSchema) {
            this.rpgSchema = rpgSchema;
        }

        public Long getDefaultWorldbookId() {
            return defaultWorldbookId;
        }

        public void setDefaultWorldbookId(Long defaultWorldbookId) {
            this.defaultWorldbookId = defaultWorldbookId;
        }
    }
}
