package com.chronicle.tavern.dto;

import java.util.List;
import java.util.Map;

public class UpdateSessionWorldbooksRequest {

    private List<Long> mountedWorldbookIds;
    private Map<Long, Boolean> entryOverrides;

    public List<Long> getMountedWorldbookIds() {
        return mountedWorldbookIds;
    }

    public void setMountedWorldbookIds(List<Long> mountedWorldbookIds) {
        this.mountedWorldbookIds = mountedWorldbookIds;
    }

    public Map<Long, Boolean> getEntryOverrides() {
        return entryOverrides;
    }

    public void setEntryOverrides(Map<Long, Boolean> entryOverrides) {
        this.entryOverrides = entryOverrides;
    }
}
