# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Busy young and middle-aged adults using fragmented pockets of leisure time (5–15 minutes per session) on desktop web who want fast, emotionally engaging, self-authored interactive short-script RPG stories without configuring enthusiast-level AI parameters.

## Product Purpose

ChronicleTavern (编年史酒馆) lets users turn a single-sentence story idea into a playable, goal-driven interactive short script with lightweight RPG progression, persistent world lore, multiple player personas, and parallel-universe story branching. Success means a user can go from an empty library to playing a focused 8–15 turn story, reaching a satisfying ending summary, and replaying alternate branches with zero technical friction.

## Positioning

Combines effortless one-sentence short-script creation and goal-paced endings with three distinctive capabilities rarely unified in lightweight RP tools: real-time lightweight RPG stats & read-only narrative milestones, an interactive parallel-universe story tree (branching, time-travel, alternate endings), and reusable worldbooks powered by invisible background keyword injection.

## Operating Context

- Primary usage: 5–15 minute desktop web sessions (primarily evening/relaxed leisure context, with light mode available for daytime use).
- Core workflow loop (aligned with Issues #13–#17):
  1. Sign in / register an isolated multi-user account.
  2. Configure an OpenAI-compatible model via BYOK (common provider presets + recommended model + API Key, with custom endpoint fallback; in-place two-step key setup modal if triggered unconfigured).
  3. Create or select a short script in the Character/Script Library (one-sentence idea + RPG template -> AI generates character, scenario, session goal, opening line, companion worldbook, 2–3 core stats, and 2–3 read-only milestones; manual editing also supported).
  4. Optionally organize reusable worldbooks (title, summary, entries, enable toggle, one-sentence AI expansion — trigger modes, keywords, and priorities remain hidden backend mechanics).
  5. Play in the fixed three-column Chat Workbench: stream story dialogue, use on-demand "帮我想一句" (3 directional reply suggestions) when stuck, track session goal/stats/milestones, switch player personas, toggle mounted worldbooks, explore/fork/rewind alternate timelines in the Vue Flow story universe graph, and receive automatic ending detection with concise ending summaries.

## Capabilities and Constraints

- Confirmed 4-section main application architecture (per Issues #13–#17):
  1. 我的剧本 / 角色库 (`/characters`, default home, unified AI creation + empty-state quick start)
  2. 世界观管理 (`/worldbooks`, simplified lore management + one-sentence AI expansion)
  3. 对话工作台 (`/chat`, fixed desktop three-column layout + Vue Flow story universe graph + ending summary + on-demand reply suggestions)
  4. 设置 (`/settings`, BYOK model presets & default selection, player personas CRUD, user profile)
  Plus `/login` for authentication.
- Confirmed removals (out of scope for redesign per Issues #13–#17): standalone Workshop route (`/workshop`), single-field AI polish modal, SillyTavern V2 PNG/JSON import & export, 6-slot emotion sprite uploads (single avatar + mood aura only), example dialogue & raw system prompt editors, RPG inventory & status tags, hand-written RPG trigger rule expressions, 5 sampling parameters & non-settings model selectors, per-entry worldbook session overrides, chat token/trimming telemetry bars, and heavy Markdown chronicle/light-novel export.
- Technical stack: Vue 3, Vite, TypeScript, Tailwind CSS, Element Plus, Vue Flow; Spring Boot 3 + MyBatis-Plus + MySQL 9.x backend with SSE streaming and AES-GCM encrypted BYOK keys.
- Shell constraint confirmed by user: retain a minimal collapsible left sidebar (macOS-style) while eliminating redundant top page-title headers and nested section header cards; chat workbench keeps its fixed three-column desktop layout.

## Brand Commitments

- Name: 编年史酒馆 · ChronicleTavern.
- Confirmed user binding references: Apple official website / Apple TV+ & Pro editorial clarity, restraint, and information de-noising; default dark immersive theater mode with one-click light theme switch; retain restrained warm gold as a signature brand accent rather than saturating chrome.

## Evidence on Hand

- Existing full-stack repository at `/Users/haocanlan/Code/ChronicleTavern` (`frontend/` and `backend/`).
- Product refactoring specifications in GitHub Issues `#13`, `#14`, `#15`, `#16`, `#17`.
- Built-in 6 avatar presets and user-uploaded single character/persona avatars; no third-party stock photos or external demo accounts to fabricate.

## Product Principles

1. **Zero Technical Friction**: Hide prompt engineering, sampling parameters, token telemetry, and worldbook matching mechanics behind sensible defaults and AI automation.
2. **Short-Session Momentum**: Every script revolves around a clear session goal paced for 8–15 turns, with on-demand reply inspiration and crisp ending closure.
3. **Content Over Chrome**: Stories, characters, choices, and branching timelines lead the screen; controls stay quiet until needed.
4. **Replayable Parallel Worlds**: Branching, rewinding, and exploring alternate outcomes should feel effortless and inviting rather than like a developer graph tool.
