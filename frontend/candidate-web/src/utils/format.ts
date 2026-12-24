export interface StatusMeta {
  label: string
  tone: 'success' | 'warning' | 'danger' | 'info' | 'neutral'
  step?: number
}

export const APPLICATION_PIPELINE_STEPS = [
  { key: 'SUBMITTED', label: '已投递' },
  { key: 'SCREENED', label: '智能初筛' },
  { key: 'INTERVIEW_INVITED', label: '面试邀约' },
  { key: 'AI_INTERVIEWING', label: 'AI 面试中' },
  { key: 'EVALUATED', label: '评估完成' },
  { key: 'OFFER_SENT', label: '已发 Offer' },
  { key: 'HIRED', label: '已录用' }
] as const

export function getApplicationStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'SUBMITTED':
      return { label: '已投递', tone: 'info', step: 0 }
    case 'MATCHING':
      return { label: '智能匹配中', tone: 'info', step: 0 }
    case 'SCREENED':
      return { label: '初筛通过', tone: 'info', step: 1 }
    case 'INTERVIEW_INVITED':
      return { label: '待参加面试', tone: 'warning', step: 2 }
    case 'AI_INTERVIEWING':
      return { label: 'AI 面试中', tone: 'warning', step: 3 }
    case 'EVALUATED':
      return { label: '面试评估完成', tone: 'info', step: 4 }
    case 'OFFER_SENT':
      return { label: '已发 Offer', tone: 'success', step: 5 }
    case 'HIRED':
      return { label: '已确认入职', tone: 'success', step: 6 }
    case 'REJECTED':
      return { label: '暂不匹配', tone: 'neutral', step: -1 }
    default:
      return { label: status || '处理中', tone: 'neutral', step: 0 }
  }
}

export function getInterviewStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'INVITED':
      return { label: '待开始', tone: 'warning' }
    case 'IN_PROGRESS':
      return { label: '进行中', tone: 'info' }
    case 'COMPLETED':
      return { label: '已完成', tone: 'success' }
    case 'CANCELLED':
      return { label: '已取消', tone: 'neutral' }
    default:
      return { label: status || '未知', tone: 'neutral' }
  }
}

export const INTERVIEW_STAGE_STEPS = [
  { key: 'OPENING', label: '开场破冰' },
  { key: 'TECHNICAL', label: '技术深挖' },
  { key: 'ARCHITECTURE', label: '场景架构' },
  { key: 'CLOSING', label: '综合评估' }
] as const

export function getInterviewStageLabel(stage?: string | null): string {
  switch ((stage || '').toUpperCase()) {
    case 'OPENING':
      return '开场破冰'
    case 'FUNDAMENTALS':
    case 'TECHNICAL':
    case 'CORE_TECH':
    case 'DEEP_DIVE':
      return '技术深挖'
    case 'PROJECT':
    case 'PROJECT_DEEP_DIVE':
    case 'ARCHITECTURE':
    case 'SYSTEM_DESIGN':
    case 'FOLLOW_UP':
      return '场景架构'
    case 'BEHAVIORAL':
      return '综合素质'
    case 'CLOSING':
    case 'SUMMARY':
    case 'COMPLETED':
      return '综合评估'
    default:
      return stage || '开场破冰'
  }
}

export function getInterviewStageIndex(stage?: string | null, completed = false): number {
  if (completed) return 3
  switch ((stage || '').toUpperCase()) {
    case 'OPENING':
      return 0
    case 'FUNDAMENTALS':
    case 'TECHNICAL':
    case 'CORE_TECH':
    case 'DEEP_DIVE':
      return 1
    case 'PROJECT':
    case 'PROJECT_DEEP_DIVE':
    case 'ARCHITECTURE':
    case 'SYSTEM_DESIGN':
    case 'FOLLOW_UP':
    case 'BEHAVIORAL':
      return 2
    case 'CLOSING':
    case 'SUMMARY':
    case 'COMPLETED':
      return 3
    default:
      return 0
  }
}

export function getRecommendationMeta(rec?: string | null): StatusMeta {
  switch (rec) {
    case 'STRONG_HIRE':
    case 'STRONG_RECOMMEND':
      return { label: '强烈推荐', tone: 'success' }
    case 'HIRE':
    case 'RECOMMEND':
      return { label: '建议录用', tone: 'success' }
    case 'HOLD':
    case 'BORDERLINE':
      return { label: '待定复评', tone: 'warning' }
    case 'NO_HIRE':
    case 'NOT_RECOMMEND':
      return { label: '暂不推荐', tone: 'danger' }
    default:
      return { label: rec || '待评估', tone: 'neutral' }
  }
}

export function getOfferStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'SENT':
      return { label: '待确认', tone: 'warning' }
    case 'ACCEPTED':
      return { label: '已接受', tone: 'success' }
    case 'DECLINED':
      return { label: '已婉拒', tone: 'neutral' }
    case 'EXPIRED':
      return { label: '已过期', tone: 'danger' }
    default:
      return { label: status || '-', tone: 'neutral' }
  }
}

export function getFairModeLabel(mode?: string | null): string {
  switch (mode) {
    case 'ONLINE':
      return '线上专场'
    case 'OFFLINE':
      return '线下专场'
    case 'HYBRID':
      return '线上 + 线下'
    default:
      return mode || '专场活动'
  }
}

export function getFairStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'LIVE':
      return { label: '进行中', tone: 'success' }
    case 'UPCOMING':
      return { label: '即将开始', tone: 'info' }
    case 'ENDED':
      return { label: '已结束', tone: 'neutral' }
    default:
      return { label: status || '筹备中', tone: 'neutral' }
  }
}

export function getNotificationCategoryLabel(category?: string | null): string {
  switch (category) {
    case 'APPLICATION':
      return '投递进展'
    case 'INTERVIEW':
      return '面试通知'
    case 'OFFER':
      return 'Offer 消息'
    case 'AUDIT':
      return '审核通知'
    case 'SYSTEM':
      return '系统消息'
    default:
      return category || '消息'
  }
}

export function getIntentTypeLabel(intentType?: string | null): string {
  switch (intentType) {
    case 'JOB_SEARCH':
      return '职位检索'
    case 'SALARY_INQUIRY':
      return '薪资查询'
    case 'COMPANY_INQUIRY':
      return '企业查询'
    case 'CAREER_ADVICE':
      return '求职咨询'
    default:
      return '智能检索'
  }
}

export function formatDateTime(raw?: string | null, short = false): string {
  if (!raw) return '待定'
  const normalized = raw.replace('T', ' ').replace(/\.\d+$/, '')
  const match = normalized.match(/^(\d{4})-(\d{2})-(\d{2})(?:\s+(\d{2}):(\d{2}))?/)
  if (!match) return normalized
  const [, y, m, d, hh = '09', mm = '00'] = match
  return short ? `${m}-${d} ${hh}:${mm}` : `${y}-${m}-${d} ${hh}:${mm}`
}

export function formatNowTime(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(now.getHours())}:${pad(now.getMinutes())}`
}

export function formatScore(score?: number | null): string {
  if (score == null || Number.isNaN(Number(score))) return '-'
  const rounded = Math.round(Number(score) * 10) / 10
  return Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1)
}

export function localizeOperator(operator?: string | null): string {
  if (!operator) return '系统自动处理'
  const lower = operator.trim().toLowerCase()
  if (lower.includes('matching')) return 'AI 人岗匹配引擎'
  if (lower.includes('interview')) return 'AI 面试评估引擎'
  if (lower.includes('kafka') || lower === 'system') return '平台自动调度'
  if (lower.startsWith('hr_') || lower === 'hr') return '企业招聘方'
  if (lower.startsWith('cand_')) return '求职者本人'
  if (lower === 'admin') return '平台管理员'
  return operator
}

const ENUM_TEXT_REPLACEMENTS: [RegExp, string][] = [
  [/\bSTRONG_RECOMMEND\b/g, '强烈推荐'],
  [/\bNOT_RECOMMEND\b/g, '暂不推荐'],
  [/\bRECOMMEND\b/g, '建议推荐'],
  [/\bBORDERLINE\b/g, '待定复核'],
  [/\bSTRONG_HIRE\b/g, '强烈推荐录用'],
  [/\bNO_HIRE\b/g, '暂不录用'],
  [/\bHIRE\b/g, '建议录用'],
  [/\bHOLD\b/g, '待定复评']
]

export function sanitizeAiSummary(text?: string | null): string {
  if (!text) return ''
  let out = text
  for (const [pattern, label] of ENUM_TEXT_REPLACEMENTS) {
    out = out.replace(pattern, label)
  }
  return out
}
