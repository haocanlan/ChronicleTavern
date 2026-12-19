<script setup lang="ts">
import { computed } from 'vue'
import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'

const props = defineProps<{
  content: string
  streaming?: boolean
}>()

const md = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true,
  typographer: true
})

const renderedHtml = computed(() => {
  const raw = props.content || ''
  if (!raw) return ''
  const html = md.render(raw)
  return DOMPurify.sanitize(html, {
    USE_PROFILES: { html: true }
  })
})
</script>

<template>
  <div class="tavern-markdown" :class="{ 'is-streaming': streaming }">
    <!-- eslint-disable-next-line vue/no-v-html -->
    <div v-if="renderedHtml" class="tavern-markdown-body" v-html="renderedHtml" />
    <span v-if="streaming" class="tavern-typewriter-cursor" aria-hidden="true" />
  </div>
</template>

<style scoped>
.tavern-markdown {
  font-size: 0.985rem;
  line-height: 1.78;
  letter-spacing: 0.004em;
  word-break: break-word;
  color: var(--tavern-text-primary);
}

.tavern-markdown-body :deep(p) {
  margin: 0 0 0.78em 0;
}

.tavern-markdown-body :deep(p:last-child) {
  margin-bottom: 0;
}

.tavern-markdown-body :deep(em) {
  color: var(--tavern-text-secondary);
  font-style: italic;
}

.tavern-markdown-body :deep(strong) {
  color: var(--tavern-text-primary);
  font-weight: 700;
}

.tavern-markdown-body :deep(blockquote) {
  margin: 0.65em 0;
  padding: 0.45em 0.85em;
  border-left: 3px solid var(--tavern-accent);
  background: var(--tavern-accent-soft);
  border-radius: 0 8px 8px 0;
  color: var(--tavern-text-secondary);
}

.tavern-markdown-body :deep(ul),
.tavern-markdown-body :deep(ol) {
  margin: 0.5em 0 0.65em 0;
  padding-left: 1.35em;
}

.tavern-markdown-body :deep(li) {
  margin: 0.2em 0;
}

.tavern-markdown-body :deep(h1),
.tavern-markdown-body :deep(h2),
.tavern-markdown-body :deep(h3) {
  margin: 0.7em 0 0.4em 0;
  font-weight: 700;
  color: var(--tavern-accent-bright);
  line-height: 1.35;
}

.tavern-markdown-body :deep(h1) {
  font-size: 1.2rem;
}

.tavern-markdown-body :deep(h2) {
  font-size: 1.08rem;
}

.tavern-markdown-body :deep(h3) {
  font-size: 0.98rem;
}

.tavern-markdown-body :deep(code) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 0.85em;
  padding: 0.12em 0.38em;
  border-radius: 5px;
  background: var(--tavern-bg-elevated);
  border: 1px solid var(--tavern-border-subtle);
}

.tavern-markdown-body :deep(pre) {
  margin: 0.65em 0;
  padding: 0.75em 0.95em;
  border-radius: 10px;
  background: var(--tavern-bg-elevated);
  border: 1px solid var(--tavern-border-subtle);
  overflow-x: auto;
}

.tavern-markdown-body :deep(pre code) {
  background: transparent;
  border: 0;
  padding: 0;
}

.tavern-markdown-body :deep(hr) {
  border: 0;
  border-top: 1px solid var(--tavern-border-subtle);
  margin: 0.8em 0;
}

.tavern-markdown-body :deep(a) {
  color: var(--tavern-accent-bright);
  text-decoration: underline;
}

.tavern-typewriter-cursor {
  display: inline-block;
  width: 7px;
  height: 1.05em;
  margin-left: 3px;
  vertical-align: -0.15em;
  border-radius: 2px;
  background: var(--tavern-accent-bright);
  animation: tavern-blink 0.9s steps(2, start) infinite;
}

@keyframes tavern-blink {
  0%,
  45% {
    opacity: 1;
  }
  50%,
  100% {
    opacity: 0.12;
  }
}
</style>
