package com.chronicle.tavern.dto;

public class CheckoutNodeRequest {

    private Boolean followToLeaf = false;

    public Boolean getFollowToLeaf() {
        return followToLeaf;
    }

    public void setFollowToLeaf(Boolean followToLeaf) {
        this.followToLeaf = followToLeaf;
    }
}
