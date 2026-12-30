import { inject, onBeforeUnmount, provide, shallowRef, watch, type InjectionKey } from 'vue'

export interface Confirmation {
  title: string
  message: string
  cancelText?: string
  action?: 'leave' | 'close'
}

type Ask = (options: Confirmation, validWhile: () => boolean) => Promise<boolean>
const key: InjectionKey<Ask> = Symbol('project-confirmation')

export function provideConfirmation() {
  const confirmation = shallowRef<Confirmation & { finish: (accepted: boolean) => void }>()
  let pending: Promise<boolean>
  const ask: Ask = (options, validWhile) => {
    // 连续后退时由路由器处理最后一次导航。关闭回执与离开页面不能共用一次确认。
    if (confirmation.value) {
      return confirmation.value.action !== 'close' && options.action !== 'close'
        ? pending
        : Promise.resolve(false)
    }
    pending = new Promise<boolean>((resolve) => {
      function finish(accepted: boolean) {
        if (confirmation.value?.finish !== finish) return
        stop()
        confirmation.value = undefined
        resolve(accepted && validWhile())
      }
      // 等待选择时后台任务可能已经结束或返回临时回执。
      const stop = watch(validWhile, (valid) => {
        if (!valid) finish(false)
      })
      confirmation.value = { ...options, finish }
    })
    return pending
  }
  provide(key, ask)
  onBeforeUnmount(() => confirmation.value?.finish(false))
  return { confirmation, ask }
}

export function useConfirmation() {
  return inject(key)!
}
