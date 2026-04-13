import { ref } from 'vue'
import { defineStore } from 'pinia'

export type ThemeMode = 'white' | 'dark'

export const useThemeStore = defineStore('theme', () => {
  const themeMode = ref<ThemeMode>((localStorage.getItem('theme_mode') as ThemeMode) || 'white')
  const customBackground = ref<string>(localStorage.getItem('custom_background') || '')

  function setTheme(mode: ThemeMode) {
    themeMode.value = mode
    localStorage.setItem('theme_mode', mode)
  }

  function setBackground(url: string) {
    customBackground.value = url
    localStorage.setItem('custom_background', url)
  }

  function clearBackground() {
    customBackground.value = ''
    localStorage.removeItem('custom_background')
  }

  return {
    themeMode,
    customBackground,
    setTheme,
    setBackground,
    clearBackground,
  }
})
