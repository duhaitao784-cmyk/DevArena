import { Bot, ClipboardCheck, MessagesSquare, ScanSearch } from '@lucide/vue'

export const version = __APP_VERSION__
export const arenaMark = '/arena.svg'
// Both Compose builds use the local model and container-only learner addresses.
export const javaPractice = import.meta.env.MODE === 'practice'
export const bundledDemo = import.meta.env.MODE === 'compose' || javaPractice
export const environmentLabel = javaPractice ? 'Java 实战' : '本地演示'
export const practiceGoal =
  '王经理收到了一笔十天后的预约。问清哪些时段能订，修复 BookingWindow.java，让查询空位和创建预约遵守同一条规则。'
const practiceCompose = 'docker compose -f compose.yaml -f compose.practice.yaml'
export const composeCommand = javaPractice ? practiceCompose : 'docker compose'
export const startPractice = practiceCompose + ' up -d --build --wait'
export const rebuildStarter = startPractice + ' --no-deps study-room'
export const repository = 'https://github.com/duhaitao784-cmyk/DevArena'
export const starterGuide = repository + '/tree/main/dev-arena-starters/study-room-starter'

export const scenes = {
  'study-room': {
    cover: '/scenarios/study-room-ink.webp',
    person: '王经理',
    role: '自习室店主',
    question: javaPractice ? '能不能预约下个月的座位？' : '平时顾客是怎么预约座位的？',
    followUp: '顾客最多能提前几天预约座位？',
  },
  'tea-shop': {
    cover: '/scenarios/tea-shop-ink.webp',
    person: '林店长',
    role: '茶饮店店长',
    question: '如果顾客想取消订单，店里怎么处理？',
    followUp: '同一单里，每杯饮品能分别选甜度和冰量吗？',
  },
}

export function scenePresentation(id: string) {
  return Object.hasOwn(scenes, id)
    ? scenes[id as keyof typeof scenes]
    : {
        cover: '/arena.webp',
        person: 'AI 甲方',
        role: '业务负责人',
        question: '您最希望这个系统解决什么问题？',
        followUp: '能举个具体例子，说明有哪些必须遵守的业务规则吗？',
      }
}

export const agentIcon = (id: string) => {
  switch (id) {
    case 'client':
      return MessagesSquare
    case 'requirement-analyst':
      return ScanSearch
    case 'project-reviewer':
      return ClipboardCheck
    default:
      return Bot
  }
}

export const capabilityLabels: Record<string, string> = {
  CHAT: '业务问答',
  STREAM_CHAT: '流式访谈',
  EXTRACT_REQUIREMENTS: '提取需求',
  ASK_REQUIREMENTS: '需求问答',
  REVIEW_PROJECT: '项目评审',
  REVIEW_DELIVERY: '甲方交付反馈',
}
