import type { CaseEntryType, VisitDetail } from './types';

export function latest(visit: VisitDetail, type: CaseEntryType): string | null {
  return visit.caseLog.filter((entry) => entry.type === type).at(-1)?.content ?? null;
}

export function patientAnswers(visit: VisitDetail) {
  const pairs: { id: number; question: string; answer?: string; correction?: string; clarification: boolean }[] = [];
  for (const entry of visit.caseLog) {
    if (entry.type === 'QUESTION' || entry.type === 'CLARIFICATION_QUESTION') {
      pairs.push({ id: entry.sequenceNo, question: entry.content, clarification: entry.type === 'CLARIFICATION_QUESTION' });
    } else if (entry.type === 'ANSWER' && pairs.length) {
      pairs[pairs.length - 1].answer = entry.content;
    } else if (entry.type === 'ANSWER_EDIT') {
      const match = /^Q(\d+):\s?([\s\S]*)$/.exec(entry.content);
      const pair = match && pairs[Number(match[1]) - 1];
      if (pair) pair.correction = match[2];
    }
  }
  return pairs;
}
