// Savo stiliaus patvirtinimo langas vietoj naršyklės confirm() / prompt().
// Rodo components/Dialog.svelte (įdėtas App.svelte). Vienu metu – vienas langas; naujas uždaro seną
// kaip „Atšaukti“.

export type Ask = { title: string; text?: string; ok: string; cancel?: string; input?: { value?: string; placeholder?: string; max?: number } }
type Open = Ask & { id: number; value: string; done: (yes: boolean) => void }

export const dialog = $state<{ cur: Open | null }>({ cur: null })

let n = 0

function open(a: Ask): Promise<{ yes: boolean; value: string }> {
  dialog.cur?.done(false)
  const id = ++n
  return new Promise((resolve) => {
    // $state objektą apgaubia proxy – lyginama pagal id, ne ===.
    dialog.cur = {
      ...a, id, value: a.input?.value || '',
      done: (yes) => {
        const value = dialog.cur?.id === id ? dialog.cur.value : ''
        if (dialog.cur?.id === id) dialog.cur = null
        resolve({ yes, value })
      },
    }
  })
}

/** Patvirtinimas: true – „ok“, false – atšaukta. */
export const ask = (a: Ask): Promise<boolean> => open(a).then((r) => r.yes)

/** Langas su teksto lauku: įvestas tekstas arba null (atšaukta). */
export const askText = (a: Ask & { input: NonNullable<Ask['input']> }): Promise<string | null> =>
  open(a).then((r) => (r.yes ? r.value : null))
