// Types matching the JSON returned by the Spring Boot backend.

export type VisitStatus =
  | 'CREATED'
  | 'TRANSCRIBING'
  | 'SUMMARISING'
  | 'FOLLOW_UP'
  | 'REVIEW'
  | 'FORMATTING'
  | 'READY'
  | 'FAILED';

export type CaseEntryType =
  | 'PATIENT_PROFILE'
  | 'CLARIFICATION_PLAN'
  | 'CLARIFICATION_QUESTION'
  | 'TRANSCRIPT'
  | 'RECORDING_TRANSCRIPT'
  | 'REPORT_EXTRACTION'
  | 'INITIAL_SUMMARY'
  | 'QUESTION'
  | 'ANSWER'
  | 'DESCRIPTION_EDIT'
  | 'ANSWER_EDIT'
  | 'SUBMITTED'
  | 'UPDATED_SUMMARY'
  | 'FINAL_SUMMARY';

export interface AuthResponse {
  token: string;
  userId: number;
  role: 'PATIENT' | 'DOCTOR';
  fullName: string;
}

export interface QueueItem {
  visitId: number;
  patientId: number;
  patientName: string | null;
  patientAge: number | null;
  patientGender: string | null;
  chiefComplaint: string | null;
  complaintCategory: string | null;
  status: VisitStatus;
  hasWarnings: boolean;
  createdAt: string;
  updatedAt: string;
  submittedAt: string;
}

export interface HealthProfile {
  knownConditions: string | null;
  place: string | null;
  medicalHistory: string | null;
  familyHistory: string | null;
  otherHealthInfo: string | null;
}

export interface PatientInfo extends HealthProfile {
  id: number;
  fullName: string | null;
  age: number | null;
  gender: string | null;
  healthHistoryVersions: { id: number; label: string; createdAt: string; profile: HealthProfile }[];
}

export interface CaseEntry {
  sequenceNo: number;
  type: CaseEntryType;
  content: string;
  createdAt: string;
}

export interface ReportDetail {
  id: number;
  originalFilename: string;
  contentType: string;
  uploadedAt: string;
  reportType: string | null;
  intakeCategory?: 'REPORT' | 'PRESCRIPTION_OR_MEDICINE';
  reportDate: string | null;
  extractionStatus: 'PENDING' | 'DONE' | 'FAILED';
  extractionConfidence: 'HIGH' | 'MEDIUM' | 'LOW' | null;
  extractedText: string | null;
  extractionError: string | null;
}

export interface VisitDetail {
  visitId: number;
  status: VisitStatus;
  complaintCategory: string | null;
  chiefComplaint: string | null;
  questionsAsked: number;
  maxQuestions: number;
  failureReason: string | null;
  canRetry: boolean;
  createdAt: string;
  updatedAt: string;
  submittedAt: string;
  patient: PatientInfo;
  finalSummary: string | null;
  summaryTemplateId: string | null;
  warnings: string[];
  transcript: string | null;
  intakeSourceVisitId: number | null;
  summary: VisitSummary | null;
  consultation: Consultation | null;
  caseLog: CaseEntry[];
  reports: ReportDetail[];
}

export interface VisitSummary {
  sections: { title: string; body: string }[];
  warnings: string[];
  briefing?: ClinicalBrief | null;
}

export interface BriefFact {
  label: string;
  value: string;
  source: string | null;
  verify: boolean;
  evidence?: BriefEvidence[] | null;
}

export interface BriefEvidence {
  ref: string;
  quote?: string | null;
}

export interface ClinicalBrief {
  mainProblem: { title: string | null; details: BriefFact[]; evidence?: BriefEvidence[] | null };
  symptoms: BriefFact[];
  currentMedication: {
    items: {
      name: string; frequency: string | null; duration: string | null; details: BriefFact[];
      source: string | null; evidence?: BriefEvidence[] | null;
    }[];
    notes: BriefFact[];
  };
  labReports: {
    reportId: number; name: string; date: string | null; finding: string | null; warning: string | null;
    reportType?: string | null; labName?: string | null; extractionConfidence?: string | null;
    results: { test: string; current: string; range: string | null; flag: 'high' | 'low' | 'abnormal' | null }[];
  }[];
  healthHistory: BriefFact[];
}

export interface Consultation {
  insights: string | null;
  medicines: string | null;
  savedAt: string;
  revision?: number;
  medications?: PrescribedMedication[] | null;
}

export interface PrescribedMedication {
  name: string;
  strength: string | null;
  dose: string;
  route: string | null;
  frequency: string | null;
  duration: string | null;
  instructions: string | null;
  mealTiming?: 'BEFORE_FOOD' | 'AFTER_FOOD' | null;
}

export interface AgentLog {
  id: number;
  agentName: string;
  reportId: number | null;
  inputText: string | null;
  outputText: string | null;
  reasoning: string | null;
  provider: string | null;
  model: string | null;
  promptTokens: number | null;
  completionTokens: number | null;
  totalTokens: number | null;
  latencyMs: number | null;
  success: boolean;
  createdAt: string;
}

/** A category of follow-up questions; "general" applies to every visit. */
export interface QuestionCategory {
  id: string;
  title: string;
  hint: string;
}

/** One of the doctor's own follow-up questions. */
export interface DoctorQuestion {
  id: number;
  category: string;
  text: string;
}
