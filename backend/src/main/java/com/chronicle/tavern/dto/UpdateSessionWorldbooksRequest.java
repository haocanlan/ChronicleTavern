package com.chronicle.tavern.dto;

import java.util.List;

public class UpdateSessionWorldbooksRequest {

    private List<Long> mountedWorldbookIds;

    public List<Long> getMountedWorldbookIds() {
        return mountedWorldbookIds;
    }

    public void setMountedWorldbookIds(List<Long> mountedWorldbookIds) {
        this.mountedWorldbookIds = mountedWorldbookIds;
    }
}
