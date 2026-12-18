-- ChronicleTavern Idempotent Database Initialization Script (MySQL 9.x)
-- Creates development and test databases and initializes all 8 core tables.

CREATE DATABASE IF NOT EXISTS `chronicle_tavern`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

CREATE DATABASE IF NOT EXISTS `chronicle_tavern_test`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE `chronicle_tavern`;

CREATE TABLE IF NOT EXISTS `sys_user` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户主键 ID',
  `username` VARCHAR(64) NOT NULL COMMENT '登录用户名（唯一）',
  `password_hash` VARCHAR(255) NOT NULL COMMENT 'BCrypt 密码散列',
  `nickname` VARCHAR(64) NOT NULL COMMENT '用户昵称',
  `avatar_url` VARCHAR(512) DEFAULT NULL COMMENT '头像访问路径',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_user_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统用户表';

CREATE TABLE IF NOT EXISTS `user_persona` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '玩家人设主键 ID',
  `user_id` BIGINT NOT NULL COMMENT '归属用户 ID',
  `name` VARCHAR(64) NOT NULL COMMENT '人设名称',
  `description` TEXT DEFAULT NULL COMMENT '人设身份简介',
  `avatar_url` VARCHAR(512) DEFAULT NULL COMMENT '人设头像路径',
  `is_default` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否默认人设（0否 1是）',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_persona_user_id` (`user_id`),
  CONSTRAINT `fk_user_persona_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='玩家人设表';

CREATE TABLE IF NOT EXISTS `model_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '模型配置主键 ID',
  `user_id` BIGINT NOT NULL COMMENT '归属用户 ID',
  `name` VARCHAR(100) NOT NULL COMMENT '配置名称',
  `base_url` VARCHAR(512) NOT NULL COMMENT 'OpenAI 兼容接口地址',
  `api_key_cipher` TEXT DEFAULT NULL COMMENT 'AES-GCM 加密后的 API Key',
  `api_key_masked` VARCHAR(128) DEFAULT NULL COMMENT '脱敏展示串',
  `model_name` VARCHAR(128) NOT NULL COMMENT '模型标识',
  `sampling_params_json` JSON DEFAULT NULL COMMENT '采样参数 JSON',
  `is_builtin_mock` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否内置 Demo Mock 模型',
  `is_default` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否默认模型',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_model_config_user_id` (`user_id`),
  CONSTRAINT `fk_model_config_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模型配置表';

CREATE TABLE IF NOT EXISTS `worldbook` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '世界书主键 ID',
  `user_id` BIGINT NOT NULL COMMENT '归属用户 ID',
  `title` VARCHAR(128) NOT NULL COMMENT '世界书标题',
  `description` TEXT DEFAULT NULL COMMENT '世界书简介',
  `tags_json` JSON DEFAULT NULL COMMENT '题材标签 JSON',
  `is_public` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否公开上架',
  `clone_count` INT NOT NULL DEFAULT 0 COMMENT '克隆次数',
  `source_id` BIGINT DEFAULT NULL COMMENT '克隆来源世界书 ID',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_worldbook_user_id` (`user_id`),
  KEY `idx_worldbook_public` (`is_public`, `clone_count`),
  CONSTRAINT `fk_worldbook_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='世界书主表';

CREATE TABLE IF NOT EXISTS `worldbook_entry` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '词条主键 ID',
  `worldbook_id` BIGINT NOT NULL COMMENT '所属世界书 ID',
  `title` VARCHAR(128) NOT NULL COMMENT '词条标题',
  `trigger_mode` VARCHAR(16) NOT NULL DEFAULT 'KEYWORD' COMMENT '触发模式：CONSTANT / KEYWORD',
  `keywords_json` JSON DEFAULT NULL COMMENT '触发关键词 JSON',
  `content` MEDIUMTEXT NOT NULL COMMENT '词条正文内容',
  `priority` INT NOT NULL DEFAULT 100 COMMENT '优先级（越大越靠前）',
  `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_worldbook_entry_wb_id` (`worldbook_id`),
  CONSTRAINT `fk_worldbook_entry_wb` FOREIGN KEY (`worldbook_id`) REFERENCES `worldbook` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='世界书词条表';

CREATE TABLE IF NOT EXISTS `character_card` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '角色卡主键 ID',
  `user_id` BIGINT NOT NULL COMMENT '归属用户 ID',
  `name` VARCHAR(128) NOT NULL COMMENT '角色名称',
  `description` TEXT DEFAULT NULL COMMENT '角色描述',
  `personality` TEXT DEFAULT NULL COMMENT '性格设定',
  `scenario` TEXT DEFAULT NULL COMMENT '场景背景',
  `first_message` MEDIUMTEXT DEFAULT NULL COMMENT '开场白',
  `example_dialogue` MEDIUMTEXT DEFAULT NULL COMMENT '示例对话',
  `system_prompt` MEDIUMTEXT DEFAULT NULL COMMENT '系统提示词',
  `avatar_url` VARCHAR(512) DEFAULT NULL COMMENT '主头像路径',
  `emotion_sprites_json` JSON DEFAULT NULL COMMENT '情绪差分立绘映射 JSON',
  `rpg_schema_json` JSON DEFAULT NULL COMMENT 'RPG 模式与触发规则 JSON',
  `default_worldbook_id` BIGINT DEFAULT NULL COMMENT '默认关联世界书 ID',
  `tags_json` JSON DEFAULT NULL COMMENT '题材标签 JSON',
  `is_public` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否公开上架',
  `clone_count` INT NOT NULL DEFAULT 0 COMMENT '克隆次数',
  `source_id` BIGINT DEFAULT NULL COMMENT '克隆来源角色卡 ID',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_character_card_user_id` (`user_id`),
  KEY `idx_character_card_public` (`is_public`, `clone_count`),
  CONSTRAINT `fk_character_card_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色卡表';

CREATE TABLE IF NOT EXISTS `chat_session` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '会话主键 ID',
  `user_id` BIGINT NOT NULL COMMENT '归属用户 ID',
  `character_card_id` BIGINT NOT NULL COMMENT '角色卡 ID',
  `user_persona_id` BIGINT DEFAULT NULL COMMENT '玩家人设 ID',
  `model_config_id` BIGINT DEFAULT NULL COMMENT '当前模型配置 ID',
  `current_node_id` BIGINT DEFAULT NULL COMMENT '当前激活消息节点 ID',
  `worldbook_bindings_json` JSON DEFAULT NULL COMMENT '挂载世界书及词条开关 JSON',
  `title` VARCHAR(200) NOT NULL COMMENT '会话标题',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_chat_session_user_id` (`user_id`),
  CONSTRAINT `fk_chat_session_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对话会话表';

CREATE TABLE IF NOT EXISTS `chat_message_node` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '消息节点主键 ID',
  `session_id` BIGINT NOT NULL COMMENT '所属会话 ID',
  `parent_id` BIGINT DEFAULT NULL COMMENT '父节点 ID',
  `role` VARCHAR(16) NOT NULL COMMENT '发送方角色：SYSTEM / USER / ASSISTANT',
  `content` MEDIUMTEXT NOT NULL COMMENT '消息正文内容',
  `status` VARCHAR(32) NOT NULL DEFAULT 'COMPLETED' COMMENT '生成状态：COMPLETED / INTERRUPTED / ERROR',
  `branch_label` VARCHAR(128) DEFAULT NULL COMMENT '分支名称/标签',
  `summary` VARCHAR(255) DEFAULT NULL COMMENT '节点摘要',
  `model_name` VARCHAR(128) DEFAULT NULL COMMENT '生成所用模型标识',
  `rpg_state_snapshot_json` JSON DEFAULT NULL COMMENT '该节点 RPG 状态快照 JSON',
  `rpg_state_delta_json` JSON DEFAULT NULL COMMENT '本回合变更与触发日志 JSON',
  `sibling_order` INT NOT NULL DEFAULT 0 COMMENT '同级排序号',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_chat_node_session_parent` (`session_id`, `parent_id`),
  CONSTRAINT `fk_chat_node_session` FOREIGN KEY (`session_id`) REFERENCES `chat_session` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平行宇宙消息树节点表';
