export type MenuKey =
  | 'dashboard-overview'
  | 'dashboard-todos'
  | 'business-companies'
  | 'business-jobs'
  | 'business-jobfairs'
  | 'ai-dict'
  | 'ai-monitor'
  | 'ai-degradation'
  | 'system-users'
  | 'system-logs'
  | 'system-settings'

export interface PlatformUser {
  id: number
  username: string
  realName?: string
  email?: string
  phone?: string
  role: 'CANDIDATE' | 'RECRUITER' | 'ADMIN' | string
  companyId?: number | null
  status?: number
}

export interface MenuItemDef {
  key: MenuKey
  label: string
  group: string
  icon: string
}

export interface AdminUser {
  id: number
  username: string
  realName?: string
  email?: string
  phone?: string
  role: string
  avatarUrl?: string | null
  createdAt?: string
}

export interface Company {
  id: number
  name: string
  shortName?: string | null
  industry: string
  scale: string
  city: string
  address?: string | null
  website?: string | null
  logoUrl?: string | null
  licenseNo: string
  licenseDocUrl?: string | null
  description?: string | null
  ownerUserId: number
  auditStatus: 'PENDING' | 'APPROVED' | 'REJECTED' | string
  auditRemark?: string | null
  riskLevel: 'LOW' | 'MEDIUM' | 'HIGH' | string
  createdAt?: string
  updatedAt?: string
}

export interface JobPosting {
  id: number
  companyId: number
  companyName: string
  recruiterId: number
  title: string
  category: string
  city: string
  salaryMin: number
  salaryMax: number
  experienceYears: string
  education: string
  skillsJson?: string | null
  description: string
  requirements: string
  aiPersonaJson?: string | null
  status: 'DRAFT' | 'PENDING_AUDIT' | 'OPEN' | 'CLOSED' | 'REJECTED' | string
  auditRemark?: string | null
  headcount: number
  viewCount: number
  createdAt?: string
  updatedAt?: string
}

export interface IntentDictionary {
  syncedRedis?: boolean | null
  id: number
  dictType: 'SKILL' | 'CITY' | 'ROLE' | 'BENEFIT' | string
  canonicalTerm: string
  synonymsJson: string
  weight: number
  enabled: number
  updatedAt?: string
}

export interface JobFair {
  address?: string | null
  registrationDeadline?: string | null
  registrationClosed?: boolean
  companyLimit?: number | null
  candidateLimit?: number | null
  needAudit?: boolean
  id: number
  title: string
  theme: string
  city: string
  mode: 'ONLINE' | 'OFFLINE' | 'HYBRID' | string
  startTime?: string | null
  endTime?: string | null
  description?: string | null
  status: 'UPCOMING' | 'LIVE' | 'ENDED' | 'DRAFT' | string
  createdBy?: number
  createdAt?: string
  // Local draft / extended metadata flag
  isDraft?: boolean
  draftId?: string
}

export interface JobFairExtendedMeta {
  coverDataUrl?: string
  tags?: string[]
  address?: string
  startTime?: string
  endTime?: string
  registrationDeadline?: string
  companyLimit?: number
  candidateLimit?: number
  needAudit?: boolean
  statusOverride?: 'UPCOMING' | 'LIVE' | 'ENDED' | 'DRAFT'
  titleOverride?: string
  descriptionOverride?: string
  cityOverride?: string
  modeOverride?: 'ONLINE' | 'OFFLINE' | 'HYBRID'
}

export interface JobFairRegistration {
  reviewStatus?: 'PENDING' | 'APPROVED' | 'REJECTED'
  id: number
  fairId: number
  participantType: 'COMPANY' | 'CANDIDATE' | string
  participantId: number
  participantName: string
  boothNo?: string | null
  createdAt?: string
}

export interface JobFairDisplayItem extends JobFair {
  coverDataUrl?: string
  tags: string[]
  address?: string
  registrationDeadline?: string
  companyLimit: number
  candidateLimit: number
  needAudit: boolean
  companyCount: number
  candidateCount: number
  registrations: JobFairRegistration[]
}

export interface DailyFunnelMetric {
  id?: number
  metricDate: string
  companyId?: number
  jobViews: number
  applicationsCount: number
  screenedCount: number
  interviewsCount: number
  offersCount: number
  hiredCount: number
  avgMatchScore: number
  aiCallsTotal: number
  aiFallbackCount: number
}

export interface FunnelTotals {
  jobViews: number
  applicationsCount: number
  screenedCount: number
  interviewsCount: number
  offersCount: number
  hiredCount: number
  avgMatchScore?: number
  aiCallsTotal?: number
  aiFallbackCount?: number
}

export interface AiHealth {
  status: string
  service?: string
  version?: string
  llmConfigured?: boolean
  llmBaseUrl?: string
  llmModel?: string
  lastLlmError?: string | null
  lastEmbeddingError?: string | null
  embeddingModel?: string
  mode: string
  agents: string[]
}

export interface AgentStat {
  calls: number
  fallbacks: number
  avgLatencyMs: number
}

export interface AiMetrics {
  lastResponseModel?: string | null
  inputTokens?: number
  outputTokens?: number
  embeddingCalls?: number
  embeddingFallbacks?: number
  embeddingErrors?: number
  uptimeSeconds?: number
  totalCalls: number
  llmCalls: number
  fallbackCalls: number
  errorCalls?: number
  fallbackRate: number
  agents: Record<string, AgentStat>
}

export interface NotificationMessage {
  id: number
  eventId?: string
  userId: number
  category: string
  title: string
  content: string
  isRead: number
  createdAt?: string
}

export interface OperationLogItem {
  id: string
  time: string
  operator: string
  module: '企业审核' | '职位合规' | '招聘会管理' | '意图词典' | '智能服务' | '系统管理'
  action: string
  target: string
  result: 'SUCCESS' | 'FAILED'
  detail: string
}

export interface AdminSettings {
  autoComplianceScan: boolean
  highRiskDoubleConfirm: boolean
  fallbackAlertThreshold: number
  latencyWarnMs: number
  monitorAutoRefreshSec: number
}

export interface ToastItem {
  id: number
  type: 'success' | 'error' | 'warning' | 'info'
  message: string
}
