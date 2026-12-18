package com.chronicle.tavern.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class RpgTriggerCondition {

    private String type;        // "STAT_COMPARE" | "STATUS_HAS" | "ITEM_HAS"
    private String statKey;
    private String operator;    // ">=" | ">" | "<=" | "<" | "==" | "!="
    private Integer targetValue;
    private String tagOrItem;

    public RpgTriggerCondition() {
    }

    public static RpgTriggerCondition statCompare(String statKey, String operator, int targetValue) {
        RpgTriggerCondition c = new RpgTriggerCondition();
        c.setType("STAT_COMPARE");
        c.setStatKey(statKey);
        c.setOperator(operator);
        c.setTargetValue(targetValue);
        return c;
    }

    public static RpgTriggerCondition statusHas(String tag) {
        RpgTriggerCondition c = new RpgTriggerCondition();
        c.setType("STATUS_HAS");
        c.setTagOrItem(tag);
        return c;
    }

    public static RpgTriggerCondition itemHas(String item) {
        RpgTriggerCondition c = new RpgTriggerCondition();
        c.setType("ITEM_HAS");
        c.setTagOrItem(item);
        return c;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getStatKey() {
        return statKey;
    }

    public void setStatKey(String statKey) {
        this.statKey = statKey;
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public Integer getTargetValue() {
        return targetValue;
    }

    public void setTargetValue(Integer targetValue) {
        this.targetValue = targetValue;
    }

    public String getTagOrItem() {
        return tagOrItem;
    }

    public void setTagOrItem(String tagOrItem) {
        this.tagOrItem = tagOrItem;
    }
}
