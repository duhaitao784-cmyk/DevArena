export function downloadFile(name: string, content: string, type: string) {
  const href = URL.createObjectURL(new Blob([content], { type: type + ';charset=utf-8' }))
  const link = document.createElement('a')
  link.href = href
  link.download = name
  try {
    link.click()
  } finally {
    setTimeout(() => URL.revokeObjectURL(href), 1000)
  }
}

export function downloadMarkdown(name: string, content: string) {
  downloadFile(name, content, 'text/markdown')
}
