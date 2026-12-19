package com.chronicle.tavern.dto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SessionWorldbookBindings {

    private List<Long> mountedWorldbookIds = new ArrayList<>();
    private Map<Long, Boolean> entryOverrides = new LinkedHashMap<>();

    public SessionWorldbookBindings() {
    }

    public SessionWorldbookBindings(List<Long> mountedWorldbookIds, Map<Long, Boolean> entryOverrides) {
        this.mountedWorldbookIds = mountedWorldbookIds != null ? new ArrayList<>(mountedWorldbookIds) : new ArrayList<>();
        this.entryOverrides = entryOverrides != null ? new LinkedHashMap<>(entryOverrides) : new LinkedHashMap<>();
    }

    public static SessionWorldbookBindings empty() {
        return new SessionWorldbookBindings(new ArrayList<>(), new LinkedHashMap<>());
    }

    public List<Long> getMountedWorldbookIds() {
        return mountedWorldbookIds;
    }

    public void setMountedWorldbookIds(List<Long> mountedWorldbookIds) {
        this.mountedWorldbookIds = mountedWorldbookIds != null ? new ArrayList<>(mountedWorldbookIds) : new ArrayList<>();
    }

    public Map<Long, Boolean> getEntryOverrides() {
        return entryOverrides;
    }

    public void setEntryOverrides(Map<Long, Boolean> entryOverrides) {
        this.entryOverrides = entryOverrides != null ? new LinkedHashMap<>(entryOverrides) : new LinkedHashMap<>();
    }
}
