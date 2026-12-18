package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkshopWorldbookDraft {

    private String title;
    private String description;
    private List<String> tags = new ArrayList<>();
    private List<WorkshopWorldbookEntryDraft> entries = new ArrayList<>();

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags != null ? tags : new ArrayList<>();
    }

    public List<WorkshopWorldbookEntryDraft> getEntries() {
        return entries;
    }

    public void setEntries(List<WorkshopWorldbookEntryDraft> entries) {
        this.entries = entries != null ? entries : new ArrayList<>();
    }
}
