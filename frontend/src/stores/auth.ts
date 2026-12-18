import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { fetchMeApi, loginApi, registerApi } from '@/api/auth'
import { updateMyProfileApi } from '@/api/user'
import { TOKEN_STORAGE_KEY } from '@/api/http'
import type { LoginInput, RegisterInput, UpdateProfileInput, UserProfile } from '@/types/api'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(localStorage.getItem(TOKEN_STORAGE_KEY))
  const user = ref<UserProfile | null>(null)
  const hydrated = ref(false)
  let hydratePromise: Promise<void> | null = null

  const isAuthenticated = computed(() => Boolean(token.value && user.value))

  function setSession(nextToken: string, profile: UserProfile) {
    token.value = nextToken
    user.value = profile
    hydrated.value = true
    localStorage.setItem(TOKEN_STORAGE_KEY, nextToken)
  }

  function clearSession() {
    token.value = null
    user.value = null
    hydrated.value = true
    localStorage.removeItem(TOKEN_STORAGE_KEY)
  }

  async function hydrate(): Promise<void> {
    if (hydrated.value) return
    if (hydratePromise) return hydratePromise

    hydratePromise = (async () => {
      if (!token.value) {
        hydrated.value = true
        return
      }
      try {
        user.value = await fetchMeApi()
      } catch {
        clearSession()
      } finally {
        hydrated.value = true
        hydratePromise = null
      }
    })()

    return hydratePromise
  }

  async function register(payload: RegisterInput) {
    const res = await registerApi(payload)
    setSession(res.token, res.user)
    return res.user
  }

  async function login(payload: LoginInput) {
    const res = await loginApi(payload)
    setSession(res.token, res.user)
    return res.user
  }

  async function updateProfile(payload: UpdateProfileInput) {
    const updated = await updateMyProfileApi(payload)
    user.value = updated
    return updated
  }

  function logout() {
    clearSession()
  }

  return {
    token,
    user,
    hydrated,
    isAuthenticated,
    hydrate,
    register,
    login,
    updateProfile,
    logout
  }
})
