export interface StatusMeta {
  label: string
  tone: 'success' | 'warning' | 'danger' | 'info' | 'neutral'
}

export function getJobStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'OPEN':
      return { label: '招聘中', tone: 'success' }
    case 'PENDING_AUDIT':
      return { label: '待合规审核', tone: 'warning' }
    case 'CLOSED':
      return { label: '已关闭', tone: 'neutral' }
    case 'REJECTED':
      return { label: '已驳回', tone: 'danger' }
    case 'DRAFT':
      return { label: '草稿', tone: 'neutral' }
    default:
      return { label: status || '-', tone: 'neutral' }
  }
}

export function getApplicationStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'SUBMITTED':
      return { label: '新投递', tone: 'info' }
    case 'MATCHING':
      return { label: '匹配评估中', tone: 'info' }
    case 'SCREENED':
      return { label: '初筛通过', tone: 'info' }
    case 'INTERVIEW_INVITED':
      return { label: '已邀 AI 面试', tone: 'warning' }
    case 'AI_INTERVIEWING':
      return { label: 'AI 面试中', tone: 'warning' }
    case 'EVALUATED':
      return { label: '待发 Offer', tone: 'success' }
    case 'OFFER_SENT':
      return { label: '已发 Offer', tone: 'success' }
    case 'HIRED':
      return { label: '已确认入职', tone: 'success' }
    case 'REJECTED':
      return { label: '已淘汰', tone: 'neutral' }
    default:
      return { label: status || '-', tone: 'neutral' }
  }
}

export function getInterviewStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'INVITED':
      return { label: '待候选人进入', tone: 'warning' }
    case 'IN_PROGRESS':
      return { label: '面试进行中', tone: 'info' }
    case 'COMPLETED':
      return { label: '已完成评估', tone: 'success' }
    case 'CANCELLED':
      return { label: '已取消', tone: 'neutral' }
    default:
      return { label: status || '-', tone: 'neutral' }
  }
}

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

export function getRecommendationMeta(rec?: string | null): StatusMeta {
  switch (rec) {
    case 'STRONG_HIRE':
    case 'STRONG_RECOMMEND':
      return { label: '强烈推荐录用', tone: 'success' }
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
      return { label: rec || '待生成', tone: 'neutral' }
  }
}

export function getOfferStatusMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'SENT':
      return { label: '待候选人确认', tone: 'warning' }
    case 'ACCEPTED':
      return { label: '已接受', tone: 'success' }
    case 'DECLINED':
      return { label: '已婉拒', tone: 'danger' }
    case 'EXPIRED':
      return { label: '已过期', tone: 'neutral' }
    default:
      return { label: status || '-', tone: 'neutral' }
  }
}

export function getCompanyAuditMeta(status?: string | null): StatusMeta {
  switch (status) {
    case 'APPROVED':
      return { label: '已认证通过', tone: 'success' }
    case 'PENDING':
      return { label: '资质审核中', tone: 'warning' }
    case 'REJECTED':
      return { label: '审核被驳回', tone: 'danger' }
    default:
      return { label: status || '未提交', tone: 'neutral' }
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
      return mode || '专场招聘会'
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
      return '候选人投递'
    case 'INTERVIEW':
      return '面试进度'
    case 'OFFER':
      return 'Offer 动态'
    case 'AUDIT':
      return '资质审核'
    case 'SYSTEM':
      return '系统通知'
    default:
      return category || '通知'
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
