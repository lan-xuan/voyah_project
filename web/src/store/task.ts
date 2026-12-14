import { ref } from 'vue'
import { errorMessage } from '../api/client'

export function useStoreTask() {
  const busy = ref(false)
  const error = ref('')
  const feedback = ref('')

  async function run(action: () => Promise<void>, success = '') {
    if (busy.value) return
    busy.value = true
    error.value = ''
    feedback.value = ''
    try {
      await action()
      feedback.value = success
    } catch (failure) {
      error.value = errorMessage(failure)
    } finally {
      busy.value = false
    }
  }

  return { busy, error, feedback, run }
}
