// 保留字典的键类型，表单和筛选器都能直接使用选中的值。
export function selectOptions<T extends string>(labels: Record<T, string>) {
  return (Object.keys(labels) as T[]).map((value) => ({ value, label: labels[value] }))
}

export function filterOptions<T extends string>(all: string, labels: Record<T, string>) {
  return [{ value: '' as const, label: all }, ...selectOptions(labels)]
}
