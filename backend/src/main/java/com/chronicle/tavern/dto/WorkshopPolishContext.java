package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkshopPolishContext {

    private String idea;
    private List<String> tags;
    private List<String> personalityKeywords;
    private String styleHint;
    private String characterName;
    private String characterDescription;
    private String characterPersonality;
    private String characterScenario;
    private String worldbookTitle;
    private String entryTitle;
    private List<String> entryKeywords;

    public String getIdea() {
        return idea;
    }

    public void setIdea(String idea) {
        this.idea = idea;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public List<String> getPersonalityKeywords() {
        return personalityKeywords;
    }

    public void setPersonalityKeywords(List<String> personalityKeywords) {
        this.personalityKeywords = personalityKeywords;
    }

    public String getStyleHint() {
        return styleHint;
    }

    public void setStyleHint(String styleHint) {
        this.styleHint = styleHint;
    }

    public String getCharacterName() {
        return characterName;
    }

    public void setCharacterName(String characterName) {
        this.characterName = characterName;
    }

    public String getCharacterDescription() {
        return characterDescription;
    }

    public void setCharacterDescription(String characterDescription) {
        this.characterDescription = characterDescription;
    }

    public String getCharacterPersonality() {
        return characterPersonality;
    }

    public void setCharacterPersonality(String characterPersonality) {
        this.characterPersonality = characterPersonality;
    }

    public String getCharacterScenario() {
        return characterScenario;
    }

    public void setCharacterScenario(String characterScenario) {
        this.characterScenario = characterScenario;
    }

    public String getWorldbookTitle() {
        return worldbookTitle;
    }

    public void setWorldbookTitle(String worldbookTitle) {
        this.worldbookTitle = worldbookTitle;
    }

    public String getEntryTitle() {
        return entryTitle;
    }

    public void setEntryTitle(String entryTitle) {
        this.entryTitle = entryTitle;
    }

    public List<String> getEntryKeywords() {
        return entryKeywords;
    }

    public void setEntryKeywords(List<String> entryKeywords) {
        this.entryKeywords = entryKeywords;
    }
}
