package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class RpgTemplateService {

    private static final Set<String> VALID_TRIGGER_MODES = Set.of("ONCE", "DYNAMIC");
    private static final Set<String> VALID_CONDITION_TYPES = Set.of("STAT_COMPARE", "STATUS_HAS", "ITEM_HAS");
    private static final Set<String> VALID_OPERATORS = Set.of(">=", ">", "<=", "<", "==", "!=");

    public List<RpgTemplatePreset> listTemplates() {
        return List.of(
                buildRomanceTemplate(),
                buildTrpgTemplate()
        );
    }

    public void validateAndNormalize(RpgSchemaConfig schema) {
        if (schema == null || !schema.isEnabled()) {
            return;
        }

        if (schema.getMode() == null || schema.getMode().isBlank() || "NONE".equalsIgnoreCase(schema.getMode().trim())) {
            schema.setMode("CUSTOM");
        } else {
            schema.setMode(schema.getMode().trim().toUpperCase(Locale.ROOT));
        }

        if (schema.getTemplateKey() != null) {
            String tk = schema.getTemplateKey().trim();
            schema.setTemplateKey(tk.isEmpty() ? null : tk);
        }

        List<RpgStatDefinition> stats = schema.getStats();
        if (stats == null) {
            stats = new ArrayList<>();
            schema.setStats(stats);
        }
        Set<String> seenKeys = new HashSet<>();
        for (RpgStatDefinition stat : stats) {
            if (stat == null) {
                throw BusinessException.badRequest("RPG 数值属性定义不能为空");
            }
            if (stat.getKey() == null || stat.getKey().trim().isEmpty()) {
                throw BusinessException.badRequest("RPG 属性标识 (key) 不能为空");
            }
            String trimmedKey = stat.getKey().trim();
            if (!seenKeys.add(trimmedKey)) {
                throw BusinessException.badRequest("RPG 属性标识 (key) 不能重复：" + trimmedKey);
            }
            stat.setKey(trimmedKey);

            if (stat.getLabel() == null || stat.getLabel().trim().isEmpty()) {
                throw BusinessException.badRequest("RPG 属性名称不能为空：" + trimmedKey);
            }
            stat.setLabel(stat.getLabel().trim());

            if (stat.getMinValue() > stat.getMaxValue()) {
                throw BusinessException.badRequest("RPG 属性最小值不能大于最大值：" + trimmedKey);
            }
            if (stat.getInitialValue() < stat.getMinValue() || stat.getInitialValue() > stat.getMaxValue()) {
                throw BusinessException.badRequest("RPG 属性初始值必须在最小与最大值之间：" + trimmedKey);
            }
        }

        schema.setStatusTags(normalizeStringList(schema.getStatusTags()));
        schema.setInitialItems(normalizeStringList(schema.getInitialItems()));

        List<RpgTriggerRule> rules = schema.getTriggerRules();
        if (rules == null) {
            rules = new ArrayList<>();
            schema.setTriggerRules(rules);
        }
        for (RpgTriggerRule rule : rules) {
            if (rule == null) {
                throw BusinessException.badRequest("RPG 触发规则不能为空");
            }
            String triggerMode = rule.getTriggerMode() == null ? "" : rule.getTriggerMode().trim().toUpperCase(Locale.ROOT);
            if (!VALID_TRIGGER_MODES.contains(triggerMode)) {
                throw BusinessException.badRequest("触发模式必须是 ONCE 或 DYNAMIC");
            }
            rule.setTriggerMode(triggerMode);

            RpgTriggerCondition cond = rule.getCondition();
            if (cond == null) {
                throw BusinessException.badRequest("RPG 触发条件不能为空");
            }
            String condType = cond.getType() == null ? "" : cond.getType().trim().toUpperCase(Locale.ROOT);
            if (!VALID_CONDITION_TYPES.contains(condType)) {
                throw BusinessException.badRequest("触发条件类型必须是 STAT_COMPARE、STATUS_HAS 或 ITEM_HAS");
            }
            cond.setType(condType);

            if ("STAT_COMPARE".equals(condType)) {
                if (cond.getStatKey() == null || cond.getStatKey().trim().isEmpty()) {
                    throw BusinessException.badRequest("数值比较条件必须指定 statKey");
                }
                cond.setStatKey(cond.getStatKey().trim());

                String op = cond.getOperator() == null ? "" : cond.getOperator().trim();
                if (!VALID_OPERATORS.contains(op)) {
                    throw BusinessException.badRequest("不支持的数值比较运算符：" + op);
                }
                cond.setOperator(op);

                if (cond.getTargetValue() == null) {
                    throw BusinessException.badRequest("数值比较条件必须指定目标阈值 targetValue");
                }
            } else {
                if (cond.getTagOrItem() == null || cond.getTagOrItem().trim().isEmpty()) {
                    throw BusinessException.badRequest("状态或道具触发条件必须指定 tagOrItem");
                }
                cond.setTagOrItem(cond.getTagOrItem().trim());
            }

            if (rule.getHiddenPersonaInjection() == null || rule.getHiddenPersonaInjection().trim().isEmpty()) {
                throw BusinessException.badRequest("触发规则的隐藏人设注入 (hiddenPersonaInjection) 不能为空");
            }
            rule.setHiddenPersonaInjection(rule.getHiddenPersonaInjection().trim());

            if (rule.getMilestoneTitle() == null || rule.getMilestoneTitle().trim().isEmpty()) {
                throw BusinessException.badRequest("触发规则的里程碑标题 (milestoneTitle) 不能为空");
            }
            rule.setMilestoneTitle(rule.getMilestoneTitle().trim());

            if (rule.getId() == null || rule.getId().trim().isEmpty()) {
                rule.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 8));
            } else {
                rule.setId(rule.getId().trim());
            }
            if (rule.getName() == null || rule.getName().trim().isEmpty()) {
                rule.setName(rule.getMilestoneTitle());
            } else {
                rule.setName(rule.getName().trim());
            }
        }
    }

    private List<String> normalizeStringList(List<String> input) {
        if (input == null || input.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> result = new ArrayList<>();
        for (String item : input) {
            if (item != null) {
                String trimmed = item.trim();
                if (!trimmed.isEmpty()) {
                    result.add(trimmed);
                }
            }
        }
        return result;
    }

    private RpgTemplatePreset buildRomanceTemplate() {
        RpgSchemaConfig schema = new RpgSchemaConfig();
        schema.setEnabled(true);
        schema.setMode("ROMANCE");
        schema.setTemplateKey("romance_sim");
        schema.setStats(new ArrayList<>(List.of(
                new RpgStatDefinition("affection", "好感度", 20, 0, 100),
                new RpgStatDefinition("trust", "信赖度", 15, 0, 100),
                new RpgStatDefinition("mood", "心情值", 60, 0, 100)
        )));
        schema.setStatusTags(new ArrayList<>(List.of("初识旅人", "微醺")));
        schema.setInitialItems(new ArrayList<>(List.of("琥珀酒馆贵宾券")));
        schema.setTriggerRules(new ArrayList<>(List.of(
                new RpgTriggerRule(
                        "rom_affection_60",
                        "好感度突破 60",
                        true,
                        "ONCE",
                        RpgTriggerCondition.statCompare("affection", ">=", 60),
                        "角色对玩家的防备已经松动，在微醺与夜色中开始吐露隐藏心声，对话流露出明显的温柔与依恋。",
                        "心防松动：微光下的坦白"
                ),
                new RpgTriggerRule(
                        "rom_status_trust",
                        "激活信赖状态",
                        true,
                        "DYNAMIC",
                        RpgTriggerCondition.statusHas("信赖"),
                        "当前处于深度信赖状态，角色愿意将自身秘密或关键决定托付给玩家，主动给予偏爱与保护。",
                        "深度羁绊激活"
                ),
                new RpgTriggerRule(
                        "rom_item_keepsake",
                        "持有定情信物",
                        true,
                        "ONCE",
                        RpgTriggerCondition.itemHas("定情信物"),
                        "玩家已珍藏定情信物，角色将其视为彼此跨越时间与风雨的承诺，言辞间正式以恋人/伴侣相待。",
                        "永恒的约定"
                )
        )));
        return new RpgTemplatePreset(
                "romance_sim",
                "恋爱养成",
                "内置好感度、信赖度与心情值三维情感追踪，支持心防松动、深度羁绊与信物约定里程碑。",
                "ROMANCE",
                schema
        );
    }

    private RpgTemplatePreset buildTrpgTemplate() {
        RpgSchemaConfig schema = new RpgSchemaConfig();
        schema.setEnabled(true);
        schema.setMode("TRPG");
        schema.setTemplateKey("trpg_adventure");
        schema.setStats(new ArrayList<>(List.of(
                new RpgStatDefinition("hp", "生命值", 100, 0, 100),
                new RpgStatDefinition("san", "理智值", 80, 0, 100),
                new RpgStatDefinition("gold", "金币", 50, 0, 99999),
                new RpgStatDefinition("reputation", "声望", 10, -100, 100)
        )));
        schema.setStatusTags(new ArrayList<>(List.of("整装待发", "清醒")));
        schema.setInitialItems(new ArrayList<>(List.of("火把", "冒险者公会徽章", "止血药水")));
        schema.setTriggerRules(new ArrayList<>(List.of(
                new RpgTriggerRule(
                        "trpg_san_low",
                        "理智值跌破警戒",
                        true,
                        "DYNAMIC",
                        RpgTriggerCondition.statCompare("san", "<=", 30),
                        "玩家正处于精神动摇边缘，周边环境描述应强化诡谲幻听、阴影低语与不可名状的压迫感。",
                        "理智动摇：深渊低语"
                ),
                new RpgTriggerRule(
                        "trpg_hp_low",
                        "生命垂危警戒",
                        true,
                        "DYNAMIC",
                        RpgTriggerCondition.statCompare("hp", "<=", 20),
                        "角色或玩家已身受重伤，行动与检定面临严峻阻碍，角色会紧急提醒使用治疗道具或寻找掩体撤离。",
                        "濒危警戒"
                ),
                new RpgTriggerRule(
                        "trpg_item_key",
                        "持有古老钥匙",
                        true,
                        "ONCE",
                        RpgTriggerCondition.itemHas("古老钥匙"),
                        "古老钥匙与密室机关产生共鸣，隐藏通道与尘封文献的关键线索正式向玩家敞开。",
                        "密室之门已开启"
                )
        )));
        return new RpgTemplatePreset(
                "trpg_adventure",
                "跑团冒险",
                "内置生命值、理智值、金币与声望系统，支持 SAN 检定低语、濒危警戒与关键道具解锁密室。",
                "TRPG",
                schema
        );
    }
}
