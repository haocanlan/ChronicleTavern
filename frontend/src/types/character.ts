export type RpgMode = 'NONE' | 'ROMANCE' | 'TRPG' | 'CUSTOM'

export type RpgTriggerMode = 'ONCE' | 'DYNAMIC'

export type RpgConditionType = 'STAT_COMPARE'

export type RpgComparisonOperator = '>=' | '>' | '<=' | '<' | '==' | '!='

export interface RpgStatDefinition {
  key: string
  label: string
  initialValue: number
  minValue: number
  maxValue: number
}

export interface RpgTriggerCondition {
  type: RpgConditionType
  statKey?: string | null
  operator?: RpgComparisonOperator | null
  targetValue?: number | null
}

export interface RpgTriggerRule {
  id: string
  name: string
  enabled: boolean
  triggerMode: RpgTriggerMode
  condition: RpgTriggerCondition
  hiddenPersonaInjection: string
  milestoneTitle: string
}

export interface RpgSchemaConfig {
  enabled: boolean
  mode: RpgMode
  templateKey?: string | null
  stats: RpgStatDefinition[]
  triggerRules: RpgTriggerRule[]
}

export interface RpgTemplatePreset {
  templateKey: string
  name: string
  description: string
  mode: RpgMode
  schema: RpgSchemaConfig
}

export interface CharacterAvatarPreset {
  key: string
  label: string
  url: string
}

export interface CharacterCardRequest {
  name: string
  description?: string | null
  personality?: string | null
  scenario?: string | null
  storyGoal?: string | null
  firstMessage?: string | null
  avatarUrl?: string | null
  rpgSchema?: RpgSchemaConfig | null
  defaultWorldbookId?: number | null
  tags?: string[]
}

export interface CharacterCardResponse {
  id: number
  userId: number
  name: string
  description: string | null
  personality: string | null
  scenario: string | null
  storyGoal: string | null
  firstMessage: string | null
  avatarUrl: string | null
  rpgSchema: RpgSchemaConfig | null
  defaultWorldbookId: number | null
  defaultWorldbookTitle?: string | null
  tags: string[]
  isPublic: boolean
  cloneCount: number
  sourceId: number | null
  createdAt: string
  updatedAt: string
}

export function createEmptyRpgSchema(): RpgSchemaConfig {
  return {
    enabled: false,
    mode: 'NONE',
    templateKey: null,
    stats: [],
    triggerRules: []
  }
}

export function cloneRpgSchema(schema: RpgSchemaConfig | null | undefined): RpgSchemaConfig {
  if (!schema) {
    return createEmptyRpgSchema()
  }
  return {
    enabled: Boolean(schema.enabled),
    mode: schema.mode || (schema.enabled ? 'CUSTOM' : 'NONE'),
    templateKey: schema.templateKey ?? null,
    stats: (schema.stats || []).map((stat) => ({
      key: stat.key,
      label: stat.label,
      initialValue: Number(stat.initialValue ?? 0),
      minValue: Number(stat.minValue ?? 0),
      maxValue: Number(stat.maxValue ?? 100)
    })),
    triggerRules: (schema.triggerRules || []).map((rule) => ({
      id: rule.id || `rule-${Math.random().toString(36).slice(2, 8)}`,
      name: rule.name || '',
      enabled: rule.enabled !== false,
      triggerMode: rule.triggerMode || 'ONCE',
      condition: {
        type: 'STAT_COMPARE',
        statKey: rule.condition?.statKey ?? null,
        operator: rule.condition?.operator ?? '>=',
        targetValue: rule.condition?.targetValue ?? 0
      },
      hiddenPersonaInjection: rule.hiddenPersonaInjection || '',
      milestoneTitle: rule.milestoneTitle || ''
    }))
  }
}
