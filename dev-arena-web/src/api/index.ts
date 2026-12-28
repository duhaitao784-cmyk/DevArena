import { publicAgent, publicScenario, uniqueList, validId } from './catalog'
import { ApiError, request } from './http'

export async function listScenarios(signal?: AbortSignal) {
  const response = await request({ url: '/scenarios', signal }, (data) =>
    uniqueList(data, publicScenario),
  )
  return response.data
}

export async function getScenario(id: string, signal?: AbortSignal) {
  if (!validId(id)) throw new ApiError('SCENARIO_NOT_FOUND', '场景不存在', 404)
  const response = await request({ url: `/scenarios/${id}`, signal }, publicScenario)
  if (response.data.id !== id) throw new ApiError('INVALID_RESPONSE', '返回的场景编号不匹配')
  return response.data
}

export async function listAgents(signal?: AbortSignal) {
  const response = await request({ url: '/agents', signal }, (data) => uniqueList(data, publicAgent))
  return response.data
}
