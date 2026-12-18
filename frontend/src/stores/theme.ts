import { defineStore } from 'pinia'
import { ref } from 'vue'

export type TavernTheme = 'dark' | 'light'

const THEME_STORAGE_KEY = 'ct_tavern_theme'

export const useThemeStore = defineStore('theme', () => {
  const saved = localStorage.getItem(THEME_STORAGE_KEY)
  const theme = ref<TavernTheme>(saved === 'light' ? 'light' : 'dark')

  function applyTheme(next: TavernTheme) {
    theme.value = next
    localStorage.setItem(THEME_STORAGE_KEY, next)
    const root = document.documentElement
    root.setAttribute('data-theme', next)
    if (next === 'dark') {
      root.classList.add('dark')
    } else {
      root.classList.remove('dark')
    }
  }

  function initTheme() {
    applyTheme(theme.value)
  }

  function toggleTheme() {
    applyTheme(theme.value === 'dark' ? 'light' : 'dark')
  }

  return {
    theme,
    initTheme,
    applyTheme,
    toggleTheme
  }
})
