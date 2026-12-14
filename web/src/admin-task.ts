import { ref } from 'vue'
import { errorMessage } from './api/client'

export function useAdminTask() {
  const busy = ref(false)
  const error = ref('')
  const status = ref('')

  async function run(action: () => Promise<void>, success = '') {
    if (busy.value) return
    busy.value = true
    error.value = ''
    status.value = ''
    try {
      await action()
      status.value = success
    } catch (failure) {
      error.value = errorMessage(failure)
    } finally {
      busy.value = false
    }
  }

  return { busy, error, status, run }
}
