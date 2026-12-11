import { latest, patientAnswers } from './patientResponses';
import type { VisitDetail } from './types';

export const regions = {
  head: { name: 'Head', aliases: 'headaches?|head|forehead|temples?' },
  face: { name: 'Face', aliases: 'face|cheeks?|jaw|eyes?|ears?|nose|teeth|tooth|gums?' },
  neck: { name: 'Neck', aliases: 'neck|throat' },
  shoulder: { name: 'Shoulder', aliases: 'shoulders?' },
  chest: { name: 'Chest', aliases: 'chest|ribs?|breastbone|sternum' },
  abdomen: { name: 'Abdomen', aliases: 'abdomen|stomach|belly|tummy' },
  pelvis: { name: 'Pelvis', aliases: 'pelvis|pelvic area' },
  groin: { name: 'Groin / genital area', aliases: 'groin|genital(?:ia|s| area| region)?|(?:private|intimate)[ -]+(?:area|parts?|region)|pubic area|vagina(?:l)?|vulva(?:r)?|labia(?:l)?|penis|penile|scrot(?:um|al)|testicles?' },
  back: { name: 'Back', aliases: '(?:(?:upper|mid|middle|lower)\x20)?back(?:aches?)?|spine' },
  arm: { name: 'Arm', aliases: '(?:upper\x20)?arms?' },
  forearm: { name: 'Forearm', aliases: 'forearms?' },
  elbow: { name: 'Elbow', aliases: 'elbows?' },
  wrist: { name: 'Wrist', aliases: 'wrists?' },
  hand: { name: 'Hand', aliases: 'hands?|fingers?|thumbs?' },
  hip: { name: 'Hip', aliases: 'hips?' },
  thigh: { name: 'Thigh', aliases: 'thighs?|hamstrings?|quads?' },
  knee: { name: 'Knee', aliases: 'knees?|kneecaps?' },
  leg: { name: 'Leg', aliases: '(?:lower\x20)?legs?|calf|calves|shins?' },
  ankle: { name: 'Ankle', aliases: 'ankles?' },
  foot: { name: 'Foot', aliases: 'foot|feet|heels?|toes?' },
} as const;

export type Region = keyof typeof regions;
export type Side = 'left' | 'right' | 'both' | 'unspecified';

interface Evidence {
  label: string;
  quote: string;
  question?: string;
  chief?: boolean;
}

export interface SymptomSite {
  id: string;
  region: Region;
  side: Side;
  detail: string;
  symptoms: string[];
  evidence: Evidence[];
  primary?: boolean;
}

const reportedDetailPatterns = [
  { label: 'Duration', pattern: /\b(?:for\s+(?:about\s+|approximately\s+|the (?:last|past)\s+)?(?:\d+|a|an|one|two|three|four|five|six|seven|eight|nine|ten|several|a few)\s+(?:hours?|days?|weeks?|months?|years?)|since\s+(?:today|yesterday|last (?:night|week|month|year)|(?:this )?(?:morning|afternoon|evening)|Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday)|(?:\d+|one|two|three|four|five|six|seven)\s+(?:hours?|days?|weeks?|months?)\s+ago)\b/i },
  { label: 'Trigger', pattern: /\b(?:worsens? (?:when|with|after)|(?:gets?|is) worse (?:when|with|after)|triggered by)\s+[^,;.!?]{2,65}/i },
  { label: 'Rating', pattern: /\b(?:rated (?:it |the pain )?|(?:severity|intensity)(?: of| is)?\s*[:=]?\s*)(?:10|[0-9])\s*(?:\/|out of\s+)\s*10\b/i },
];

export function reportedDetails(site: SymptomSite) {
  const patientEvidence = site.evidence.filter((entry) => {
    if (entry.chief) return false;
    const matches = sitesFromEvidence([entry]);
    return matches.length === 1 && matches[0].id === site.id;
  });
  return reportedDetailPatterns.flatMap(({ label, pattern }) => {
    const phrases = new RegExp(pattern.source, 'gi');
    const found = patientEvidence.flatMap(({ quote }) => {
      if (denied.test(quote)) return [];
      return [...quote.matchAll(phrases)]
        // A bounded trigger match must end at a phrase boundary.
        .filter((match) => label !== 'Trigger' || /^\s*(?:$|[,.!?;])/.test(quote.slice(match.index + match[0].length)))
        .map(([text]) => text.trim());
    });
    return new Set(found.map((text) => text.toLowerCase())).size === 1 ? [{ label, text: found[0] }] : [];
  });
}

const regionPattern = Object.entries(regions).map(([key, { aliases }]) => `(?<${key}>${aliases})`).join('|');
const sidePattern = 'left and right|right and left|both|bilateral|left|right';
const bodyParts = new RegExp(`\\b(?:(?<side>${sidePattern})[ -]+)?(?:${regionPattern})\\b`, 'gi');
const symptom = '(?:pain(?:ful|s)?|hurt(?:s|ing)?|ach(?:e|es|ing)|sore(?:ness)?|stiff(?:ness)?|swell(?:ing|s)|swollen|numb(?:ness)?|tingl(?:e|es|ing)|bruis(?:e|es|ing)|rash(?:es)?|itch(?:y|ing|es|iness)?|tender(?:ness)?|weak(?:ness)?|bleed(?:s|ing)?|cramp(?:s|ing)?|discomfort|burn(?:s|ing)|pressure|tight(?:ness)?|throbb(?:ing|s)|injur(?:y|ies|ed))';
const symptomBefore = new RegExp(`\\b(${symptom})\\b(?:\\s+(?:is|felt|mostly|mainly|localized|on|in|at|around|over|near|under|below|across|the|my|his|her|their|side|of)){0,7}[ ,]*$`, 'i');
const symptomAfter = new RegExp(`^[ ,]*(?:(?:is|are|has|have|been|was|were|feels?|gets?|a|slightly|very|really|also|still|so|and|or)\\s+){0,6}(${symptom})\\b`, 'i');
const denied = /\b(?:no|not|never|without|den(?:y|ies|ied)|free of|don['’]t|doesn['’]t|didn['’]t)\b/i;
const resolved = /\b(?:went away|has resolved|had resolved|is gone|no longer|pain[- ]free)\b/i;
const otherPerson = /\b(?:my (?:mother|father|mom|dad|wife|husband|sister|brother|child|son|daughter|friend)|family history)\b/i;
const locationQuestion = /\b(?:where|which (?:side|part|area|shoulder|arm|leg|knee|hip|hand|foot))\b/i;
const symptomPattern = new RegExp(`\\b${symptom}\\b`, 'i');

function siteSide(value?: string): Side {
  if (value === 'left' || value === 'right') return value;
  return value ? 'both' : 'unspecified';
}

export function symptomSites(visit: VisitDetail, chief?: { text: string; source: string } | null): SymptomSite[] {
  const descriptionEdit = latest(visit, 'DESCRIPTION_EDIT');
  const evidence: Evidence[] = [{
    label: descriptionEdit === null ? 'Visit description' : 'Corrected description',
    quote: descriptionEdit ?? visit.transcript ?? '',
  }];
  for (const { question, answer, correction, clarification } of patientAnswers(visit)) {
    const quote = correction ?? answer;
    if (quote) {
      evidence.push({ question, quote,
        label: correction != null ? 'Corrected answer' : clarification ? 'Intake clarification' : 'Follow-up answer' });
    }
  }

  const reported = sitesFromEvidence(evidence);
  const main = chief ? sitesFromEvidence([{ label: chief.source, quote: chief.text, chief: true }]) : [];
  const primary = new Map<string, SymptomSite>();
  for (const location of main) {
    // A generic chief complaint can use a more precise location reported by the patient.
    const matches = reported.filter((site) => site.region === location.region &&
      (!location.detail || site.detail === location.detail) &&
      (location.side === 'unspecified' || site.side === location.side));
    for (const site of matches.length ? matches : [location]) {
      primary.set(site.id, {
        ...site, primary: true,
        symptoms: site.symptoms.length ? site.symptoms : location.symptoms,
        evidence: site === location ? location.evidence : [...location.evidence, ...site.evidence],
      });
    }
  }
  return [...primary.values(), ...reported.filter((site) => !primary.has(site.id) &&
    (site.side !== 'unspecified' || ![...primary.values()].some((location) =>
      location.region === site.region && location.detail === site.detail)))];
}

function sitesFromEvidence(evidence: Evidence[]): SymptomSite[] {
  const sites = new Map<string, SymptomSite>();
  for (const source of evidence) {
    const asksLocation = !!source.question && locationQuestion.test(source.question) && symptomPattern.test(source.question);
    for (const part of source.quote.split(/[.!?;\n]+|\b(?:but|however|whereas)\b/i)) {
      const quote = part.trim();
      if (!quote || otherPerson.test(quote) || resolved.test(quote)) continue;
      const shortSide = /^(?:the\s+)?(left|right|both)(?:\s+(?:side|one|sides))?$/i.exec(quote);
      const questionParts = shortSide && asksLocation && source.question ? [...source.question.matchAll(bodyParts)] : [];
      const location = shortSide && questionParts.length === 1 && !questionParts[0].groups?.side
        ? `${shortSide[1]} ${questionParts[0][0]}` : quote;
      const matches = [...location.matchAll(bodyParts)];
      for (const [index, match] of matches.entries()) {
        const groups = match.groups ?? {};
        const region = (Object.keys(regions) as Region[]).find((key) => groups[key]);
        if (!region) continue;
        const before = location.slice(0, match.index);
        const after = location.slice(match.index + match[0].length);
        // Scope denials to the current phrase and avoid treating incidental body mentions as symptoms.
        const prefix = before.split(/,\s*/).at(-1) ?? '';
        const suffix = after.split(/[,]|\band\b/i)[0];
        if (denied.test(prefix) || /^(?:\s+(?:is|are|feels?|has|have|does|do))?\s+(?:not|no|never|fine|normal|okay|ok)\b/i.test(suffix)) continue;
        const later = matches[index + 1];
        const joinedWithNext = later && /^(?:\s*(?:,|and|or)\s*(?:my\s+)?)$/i.test(
          location.slice(match.index + match[0].length, later.index));
        const previous = matches[index - 1];
        const joinedWithPrevious = previous && /^(?:\s*(?:,|and|or)\s*(?:my\s+)?)$/i.test(
          location.slice(previous.index + previous[0].length, match.index));
        const sharedSymptom = (joinedWithNext && symptomAfter.exec(location.slice(later.index + later[0].length))?.[1]) ||
          (joinedWithPrevious && !denied.test(location.slice(0, previous.index)) && symptomBefore.exec(location.slice(0, previous.index))?.[1]);
        const locationReply = (asksLocation || source.chief) && !denied.test(quote) &&
          /^(?:(?:it(?:['’]s| is)|mostly|mainly|on|in|at|around|my|his|her|their|the)\s+)*$/i.test(before) &&
          /^(?:[\s,]+(?:side|only|mostly|mainly|area))*$/i.test(after);
        const namedSymptom = /^(?:head|back)aches?$/i.test(groups[region]);
        const term = symptomAfter.exec(after)?.[1] ?? symptomBefore.exec(before)?.[1] ??
          (sharedSymptom || (namedSymptom ? 'ache' : undefined));
        if (!term && !locationReply) continue;
        const side = siteSide(groups.side?.toLowerCase());
        const qualifier = region === 'back' ? /^(upper|mid|middle|lower)/i.exec(groups[region])?.[1].toLowerCase() : undefined;
        const detail = qualifier === 'mid' ? 'middle' : qualifier ?? '';
        const id = [region, side, detail].join(':');
        const item = sites.get(id) ?? { id, region, side, detail, symptoms: [], evidence: [] };
        const symptomLabel = term && symptomName(term);
        if (symptomLabel && !item.symptoms.includes(symptomLabel)) item.symptoms.push(symptomLabel);
        if (!item.evidence.some((entry) => entry.quote === quote && entry.label === source.label)) {
          item.evidence.push({ ...source, quote });
        }
        sites.set(id, item);
      }
    }
  }
  const reported = [...sites.values()];
  return reported.filter((site) => site.side !== 'unspecified' || !reported.some((other) =>
    other.region === site.region && other.detail === site.detail && other.side !== 'unspecified'));
}

const symptomLabels: [RegExp, string][] = [
  [/^(?:pain|hurt)/i, 'Pain'], [/^ach/i, 'Ache'], [/^sore/i, 'Soreness'],
  [/^stiff/i, 'Stiffness'], [/^sw/i, 'Swelling'], [/^numb/i, 'Numbness'],
  [/^tingl/i, 'Tingling'], [/^bruis/i, 'Bruising'], [/^rash/i, 'Rash'],
  [/^itch/i, 'Itching'], [/^tender/i, 'Tenderness'], [/^weak/i, 'Weakness'],
  [/^bleed/i, 'Bleeding'], [/^cramp/i, 'Cramps'], [/^burn/i, 'Burning'],
  [/^tight/i, 'Tightness'], [/^throbb/i, 'Throbbing'], [/^injur/i, 'Injury'],
];

function symptomName(term: string): string {
  return symptomLabels.find(([pattern]) => pattern.test(term))?.[1] ?? term[0].toUpperCase() + term.slice(1).toLowerCase();
}

export function siteName(site: SymptomSite): string {
  const region = [site.detail, regions[site.region].name.toLowerCase()].filter(Boolean).join(' ');
  if (site.side === 'unspecified') return region[0].toUpperCase() + region.slice(1);
  return `${site.side[0].toUpperCase() + site.side.slice(1)} ${region}${site.side === 'both' ? 's' : ''}`;
}
