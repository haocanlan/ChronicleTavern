package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.*;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class RpgTemplateService {

    private static final Set<String> VALID_TRIGGER_MODES = Set.of("ONCE", "DYNAMIC");
    private static final Set<String> VALID_CONDITION_TYPES = Set.of("STAT_COMPARE");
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
                throw BusinessException.badRequest("触发条件类型仅支持基于核心数值比较的 STAT_COMPARE");
            }
            cond.setType(condType);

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
        schema.setTriggerRules(new ArrayList<>(List.of(
                new RpgTriggerRule(
                        "rom_affection_60",
                        "好感度突破 60",
                        true,
                        "ONCE",
                        RpgTriggerCondition.statCompare("affection", ">=", 60),
                        "角色对玩家的防备已经松动，开始吐露隐藏心声，对话流露出明显的温柔与依恋。",
                        "心防松动：微光下的坦白"
                ),
                new RpgTriggerRule(
                        "rom_trust_55",
                        "信赖度突破 55",
                        true,
                        "DYNAMIC",
                        RpgTriggerCondition.statCompare("trust", ">=", 55),
                        "当前处于深度信赖状态，角色愿意将自身秘密或关键决定托付给玩家，主动给予偏爱与保护。",
                        "深度羁绊激活"
                ),
                new RpgTriggerRule(
                        "rom_affection_85",
                        "好感度突破 85",
                        true,
                        "ONCE",
                        RpgTriggerCondition.statCompare("affection", ">=", 85),
                        "角色已将彼此视为无可替代的羁绊，言辞间倾注真挚情意，推动短剧本步入高潮告白或约定。",
                        "永恒的约定"
                )
        )));
        return new RpgTemplatePreset(
                "romance_sim",
                "恋爱",
                "追踪好感度、信赖度与心情值 3 项核心数值，自动解锁心防松动、深度羁绊与约定里程碑。",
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
                new RpgStatDefinition("reputation", "线索/声望", 15, 0, 100)
        )));
        schema.setTriggerRules(new ArrayList<>(List.of(
                new RpgTriggerRule(
                        "trpg_san_low",
                        "理智值跌破警戒",
                        true,
                        "DYNAMIC",
                        RpgTriggerCondition.statCompare("san", "<=", 30),
                        "玩家正处于精神动摇边缘，周边环境描述应强化诡谲幻听、阴影低语与压迫感。",
                        "理智动摇：深渊低语"
                ),
                new RpgTriggerRule(
                        "trpg_hp_low",
                        "生命垂危警戒",
                        true,
                        "DYNAMIC",
                        RpgTriggerCondition.statCompare("hp", "<=", 20),
                        "角色或玩家已身受重伤，行动与检定面临严峻阻碍，需要紧急寻找掩体或破局脱险。",
                        "濒危警戒"
                ),
                new RpgTriggerRule(
                        "trpg_clue_60",
                        "线索/声望突破 60",
                        true,
                        "ONCE",
                        RpgTriggerCondition.statCompare("reputation", ">=", 60),
                        "关键证据与各方线索已拼凑成型，隐藏真相与最终抉择正式向玩家敞开。",
                        "真相之门已开启"
                )
        )));
        return new RpgTemplatePreset(
                "trpg_adventure",
                "冒险",
                "追踪生命值、理智值与线索/声望 3 项核心数值，自动触发险境警戒与真相破局里程碑。",
                "TRPG",
                schema
        );
    }
}
