import { latest, patientAnswers } from './patientResponses';
import type { VisitDetail } from './types';

const definitions = [
  { id: 'pulse', label: 'Heart rate', name: 'heart rate|pulse(?: rate)?|hr', value: '(\\d{2,3})\\s*(?:bpm|beats per minute)', unit: 'bpm' },
  { id: 'pressure', label: 'Blood pressure', name: 'blood pressure|bp', value: '(\\d{2,3}\\s*[/⁄]\\s*\\d{2,3})(?:\\s*mm\\s*hg)?', unit: 'mmHg' },
  { id: 'weight', label: 'Weight', name: 'weight|i weigh', value: '(\\d{1,3}(?:\\.\\d+)?)\\s*(kilograms?|kg|pounds?|lbs?)', unit: '' },
  { id: 'height', label: 'Height', name: 'height', value: '(?:(\\d{1,3}(?:\\.\\d+)?)\\s*(centimet(?:er|re)s?|met(?:er|re)s?|cm|m|inches|in)|(\\d{1,2})\\s*(?:ft|feet|[′\'])(?:\\s*(\\d{1,2})\\s*(?:inches|in|[″"]))?)', unit: '' },
  { id: 'oxygen', label: 'Oxygen saturation', name: 'oxygen saturation|spo[₂2]|o[₂2] saturation', value: '(\\d{1,3}(?:\\.\\d+)?)\\s*%', unit: '%' },
  { id: 'temperature', label: 'Temperature', name: 'temperature|temp', value: '(\\d{2,3}(?:\\.\\d+)?)\\s*(?:°\\s*|degrees?\\s*)?([cf])', unit: '' },
  { id: 'breathing', label: 'Respiratory rate', name: 'respiratory rate|respiration rate|breathing rate|rr', value: '(\\d{1,3})\\s*(?:breaths|respirations)\\s*(?:per|/)\\s*(?:minute|min)', unit: 'breaths/min' },
] as const;

const measurementUnits: Record<string, string> = {
  kilogram: 'kg', kilograms: 'kg', lb: 'lb', lbs: 'lb', pound: 'lb', pounds: 'lb',
  centimeter: 'cm', centimeters: 'cm', centimetre: 'cm', centimetres: 'cm',
  meter: 'm', meters: 'm', metre: 'm', metres: 'm', inches: 'in',
};

const nonReading = /\b(?:no|not|never|without|if|should|target|normal|usually|expected|reference|goal|range|last (?:year|month)|used to be|(?:mother|father|brother|sister|wife|husband|friend|child)(?:['’]s)?|family history)\b/i;

export function visitVitals(visit: VisitDetail) {
  const description = latest(visit, 'DESCRIPTION_EDIT');
  const sources: { text: string; label: string; question?: string }[] = [
    { text: description ?? visit.transcript ?? '', label: description === null ? 'Visit description' : 'Corrected description' },
    ...patientAnswers(visit).map(({ question, answer, correction }) => ({
      text: correction ?? answer ?? '', label: correction == null ? 'Follow-up answer' : 'Corrected answer', question,
    })),
  ];

  const measurements = definitions.map(({ id, name, label, value, unit }) => {
    const namedReading = new RegExp(`\\b(?:${name})(?![a-z0-9])\\s*[,=:–-]?\\s*(?:(?:was|is|has been|read|measured|at)\\s+){0,2}${value}(?![\\da-z/]|\\.\\d)`, 'gi');
    const shortAnswer = new RegExp(`^\\s*${value}[.!]?\\s*$`, 'i');
    const aboutMeasure = new RegExp(`\\b(?:${name})(?![a-z0-9])`, 'i');
    const readings = new Map<string, { number: string; unit: string; quote: string; source: string }>();
    for (const source of sources) {
      const guided = source.question && aboutMeasure.test(source.question) && !nonReading.test(source.question);
      for (const part of source.text.split(/(?<=[.!?])\s+|[;\n]+/)) {
        const quote = part.trim();
        if (nonReading.test(quote)) continue;
        const matches = [...quote.matchAll(namedReading)];
        const direct = guided && !matches.length ? shortAnswer.exec(quote) : null;
        for (const match of direct ? [direct] : matches) {
          if (/^\s*(?:to|[-–])\s*\d/i.test(quote.slice(match.index + match[0].length))) continue;
          const number = match[3] ? `${match[3]}′${match[4] ? `${match[4]}″` : ''}` : match[1].replace(/\s+/g, '').replace('⁄', '/');
          const reportedUnit = match[2]?.toLowerCase() ?? '';
          const displayUnit = unit || (id === 'temperature' ? `°${reportedUnit.toUpperCase()}` : measurementUnits[reportedUnit] ?? reportedUnit);
          readings.set(number + displayUnit, { number, unit: displayUnit, quote, source: source.label });
        }
      }
    }
    return { id, label, readings: [...readings.values()] };
  });
  return [...measurements, {
    id: 'age' as const, label: 'Age',
    readings: visit.patient.age == null ? [] : [{ number: String(visit.patient.age), unit: 'yr', quote: '', source: 'Patient profile' }],
  }];
}
