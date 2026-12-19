package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SessionWorldbookBindings {

    private List<Long> mountedWorldbookIds = new ArrayList<>();

    public SessionWorldbookBindings() {
    }

    public SessionWorldbookBindings(List<Long> mountedWorldbookIds) {
        this.mountedWorldbookIds = mountedWorldbookIds != null ? new ArrayList<>(mountedWorldbookIds) : new ArrayList<>();
    }

    public static SessionWorldbookBindings empty() {
        return new SessionWorldbookBindings(new ArrayList<>());
    }

    public List<Long> getMountedWorldbookIds() {
        return mountedWorldbookIds;
    }

    public void setMountedWorldbookIds(List<Long> mountedWorldbookIds) {
        this.mountedWorldbookIds = mountedWorldbookIds != null ? new ArrayList<>(mountedWorldbookIds) : new ArrayList<>();
    }
}
