import { onScopeDispose, ref } from 'vue'

export function useMobile() {
  const query = window.matchMedia('(max-width: 780px)')
  const mobile = ref(query.matches)
  const sync = () => { mobile.value = query.matches }
  query.addEventListener('change', sync)
  onScopeDispose(() => query.removeEventListener('change', sync))
  return mobile
}
