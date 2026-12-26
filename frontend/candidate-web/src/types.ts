export type CandidateRoute =
  | 'home'
  | 'jobs'
  | 'companies'
  | 'campus'
  | 'jobfairs'
  | 'ai-assistant'
  | 'messages'
  | 'profile'
  | 'job-detail'

export type ProfileSection =
  | 'resume'
  | 'diagnosis'
  | 'favorites'
  | 'applications'
  | 'interviews'
  | 'offers'

export interface CandidateUser {
  id: number
  username: string
  realName?: string
  email?: string
  phone?: string
  role: string
  companyId?: number | null
  avatarUrl?: string | null
}

export interface CompanyInfo {
  id: number
  name: string
  shortName?: string | null
  industry: string
  scale: string
  city: string
  address?: string | null
  website?: string | null
  logoUrl?: string | null
  description?: string | null
  auditStatus?: string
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
  headcount: number
  viewCount: number
  createdAt?: string
  updatedAt?: string
}

export interface ParsedIntent {
  intentType?: string
  normalizedQuery?: string
  city?: string | null
  roles?: string[]
  skills?: string[]
  salaryMin?: number | null
  salaryMax?: number | null
  experienceYears?: string | null
  engine?: string
}

export interface JobSearchItem {
  relevanceScore: number
  job: JobPosting
}

export interface SkillMatchDimension {
  dimension: string
  status: 'high' | 'medium' | 'missing'
  label: string
}

export interface JobMatchPreview {
  score: number
  reason: string
  gap?: string
  matchedSkills: string[]
  missingSkills: string[]
  dimensions: SkillMatchDimension[]
  basisLabel: string
}

export interface ResumeDiagnosis {
  score: number
  strengths: string[]
  issues: string[]
  suggestions: string[]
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
  createdAt?: string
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

export interface InterviewMessage {
  isFollowUp?: boolean
  role: 'interviewer' | 'candidate' | string
  stage: string
  content: string
  score?: number | null
  feedback?: string | null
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
  recruiterId?: number
  candidateId: number
  candidateName: string
  interviewType?: string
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

export interface AssistantSessionMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
  time: string
  kind?: 'text' | 'jobs' | 'resume-diagnosis' | 'job-analysis' | 'interview'
  jobs?: JobSearchItem[]
  diagnosis?: ResumeDiagnosis
  analysis?: {
    job: JobPosting
    match: JobMatchPreview
  }
  interviewMeta?: {
    stage: string
    round: number
    maxRounds: number
    score?: number | null
    feedback?: string | null
    report?: InterviewReport | null
    isFollowUp?: boolean
  }
  suggestedActions?: string[]
  citedSources?: string[]
  engine?: string
}

export interface AssistantSession {
  id: string
  title: string
  mode: 'general' | 'job-search' | 'resume' | 'job-analysis' | 'mock-interview'
  updatedAt: string
  bookmarked?: boolean
  targetJobId?: number | null
  interviewRound?: number
  interviewStage?: string
  interviewDone?: boolean
  messages: AssistantSessionMessage[]
}

export interface ChatThreadMessage {
  id: string
  sender: 'me' | 'hr' | 'system'
  content: string
  time: string
  cardType?: 'resume' | 'interview' | 'job'
  cardTitle?: string
  cardSubtitle?: string
}

export interface ChatThread {
  id: string
  jobId: number
  jobTitle: string
  companyName: string
  hrName: string
  hrTitle: string
  applicationId?: number | null
  statusLabel: string
  pinned?: boolean
  unread: number
  updatedAt: string
  messages: ChatThreadMessage[]
}

export interface ToastItem {
  id: number
  type: 'success' | 'error' | 'warning' | 'info'
  message: string
}
