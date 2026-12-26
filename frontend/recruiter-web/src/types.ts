export type RecruiterMenuKey =
  | 'dashboard'
  | 'jobs'
  | 'job-publish'
  | 'talents'
  | 'resume-screen'
  | 'pipeline'
  | 'interviews'
  | 'messages'
  | 'jobfairs'
  | 'copilot'
  | 'analytics'
  | 'company'

export interface MenuItemDef {
  key: RecruiterMenuKey
  label: string
  group: string
  icon: string
}

export interface RecruiterUser {
  id: number
  username: string
  realName?: string
  email?: string
  phone?: string
  role: string
  companyId?: number | null
  avatarUrl?: string | null
}

export interface CompanyProfile {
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
  auditStatus: string
  auditRemark?: string | null
  riskLevel: string
  createdAt?: string
  updatedAt?: string
}

export interface JobPersona {
  skillWeight: number
  experienceWeight: number
  educationWeight: number
  domainWeight: number
  coreSkills: string[]
  bonusSkills: string[]
  idealProfile: string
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
  status: string
  auditRemark?: string | null
  headcount: number
  viewCount: number
  createdAt?: string
  updatedAt?: string
}

export interface JobDraft {
  draftId: string
  title: string
  category: string
  city: string
  salaryMin: number
  salaryMax: number
  experienceYears: string
  education: string
  headcount: number
  keywordsText: string
  extraRequirements: string
  description: string
  requirements: string
  persona: JobPersona | null
  updatedAt: string
}

export interface MatchDetail {
  overallScore?: number
  skillScore?: number
  experienceScore?: number
  educationScore?: number
  vectorSimilarity?: number
  matchedSkills?: string[]
  missingSkills?: string[]
  strengths?: string[]
  gaps?: string[]
  recommendation?: string
  summary?: string
}

export interface JobApplication {
  id: number
  jobId: number
  jobTitle: string
  companyId: number
  recruiterId: number
  candidateId: number
  candidateName: string
  resumeId: number
  status: string
  matchScore?: number | null
  matchDetailJson?: string | null
  matchEngine?: string | null
  hrRemark?: string | null
  createdAt?: string
  updatedAt?: string
}

export interface ApplicationEventLog {
  id: number
  applicationId: number
  eventId: string
  fromStatus?: string | null
  toStatus: string
  operator: string
  remark?: string | null
  createdAt?: string
}

export interface CandidateResume {
  id: number
  userId: number
  fullName: string
  targetRole: string
  city: string
  experienceYears: number
  education: string
  expectedSalaryMin?: number | null
  expectedSalaryMax?: number | null
  skillsJson?: string | null
  summary?: string | null
  rawText?: string | null
  aiDiagnosisScore?: number | null
  aiDiagnosisJson?: string | null
  updatedAt?: string
}

export interface InterviewMessage {
  role: string
  stage: string
  content: string
  score?: number | null
}

export interface InterviewReport {
  overallScore: number
  technicalDepth: number
  architectureDesign: number
  communication: number
  problemSolving: number
  recommendation: string
  highlights?: string[]
  risks?: string[]
  summary: string
}

export interface InterviewSession {
  id: number
  applicationId: number
  jobId: number
  jobTitle: string
  companyId: number
  candidateId: number
  candidateName: string
  status: string
  currentStage: string
  currentRound: number
  maxRounds: number
  messagesJson?: string | null
  overallScore?: number | null
  recommendation?: string | null
  evaluationReportJson?: string | null
  scoreEngine?: string | null
  createdAt?: string
  updatedAt?: string
}

export interface JobOffer {
  id: number
  applicationId: number
  interviewId?: number | null
  jobId: number
  jobTitle: string
  companyId: number
  companyName: string
  candidateId: number
  candidateName: string
  salaryMonthlyK: number
  monthsPerYear: number
  onboardDate: string
  offerLetter?: string | null
  status: string
  createdAt?: string
}

export interface DailyFunnelMetric {
  metricDate: string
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
  avgMatchScore: number
  aiCallsTotal: number
  aiFallbackCount: number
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
  mode: string
  startTime?: string | null
  endTime?: string | null
  description?: string | null
  status: string
  createdAt?: string
}

export interface JobFairRegistration {
  reviewStatus?: 'PENDING' | 'APPROVED' | 'REJECTED'
  id: number
  fairId: number
  participantType: string
  participantId: number
  participantName: string
  boothNo?: string | null
  createdAt?: string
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

export interface HrChatMessage {
  id: string
  sender: 'hr' | 'candidate' | 'system'
  content: string
  time: string
  cardType?: 'resume' | 'interview' | 'job'
  cardTitle?: string
  cardSubtitle?: string
}

export interface HrChatThread {
  id: string
  applicationId: number
  candidateId: number
  candidateName: string
  jobId: number
  jobTitle: string
  pinned?: boolean
  unread: number
  updatedAt: string
  messages: HrChatMessage[]
}

export interface QaChatMessage {
  engine?: string
  id: string
  role: 'user' | 'assistant'
  content: string
  citedSources?: string[]
  suggestedActions?: string[]
  time: string
}

export interface ToastItem {
  id: number
  type: 'success' | 'error' | 'warning' | 'info'
  message: string
}
