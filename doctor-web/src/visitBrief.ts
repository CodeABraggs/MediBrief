import type { VisitDetail, VisitSummary } from './types';

type Section = VisitSummary['sections'][number];

const groups = [
  { heading: 'Main problem', titles: /^(?:chief complaint|main problem|presenting (?:concern|complaint|problem)|reason for visit)$/i },
  { heading: 'Symptoms', titles: /^(?:symptoms?|symptom (?:history|timeline)|history of (?:the )?present illness|history and current symptoms|current symptoms)$/i },
  { heading: 'Medications', titles: /^(?:(?:current )?medications?|(?:current )?medicines)$/i },
  { heading: 'Reports and findings', titles: /^(?:lab reports?|report summary|(?:key )?(?:report |lab )?findings|investigations|reports and findings)$/i },
  { heading: 'Health history', titles: /^(?:health history|relevant past history|medical history|past medical history)$/i },
  { heading: 'To clarify', titles: /^(?:needs clarification|points to clarify|to clarify)$/i },
  { heading: 'Allergies', titles: /^(?:allergies|known allergies|drug allergies)$/i },
];

function groupIndex({ title }: Section): number {
  const label = title.replace(/\s*\([^()]*\)\s*$/, '').trim();
  return groups.findIndex(({ titles }) => titles.test(label));
}

function comparable(text: string): string {
  return text.trim().replace(/^[-*+]\s+/, '').replace(/\*\*/g, '').replace(/[.!]$/, '')
    .replace(/^(?:the patient |patient )?(?:presents with|reports|describes)\s+/i, '').trim().toLowerCase();
}

export function chiefConcern(visit: VisitDetail) {
  const complaint = visit.chiefComplaint?.trim()
    .replace(/^(?:-\s+|•\s*|\*\s+|\*+(?=[^*]+$))/, '').trim();
  if (complaint && !/^(?:not (?:specified|reported|provided|available|documented)(?: in (?:the )?(?:intake|visit))?|unknown|unclear|none|n\/?a|[-—])\.?$/i.test(complaint)) {
    return { text: complaint, source: 'Chief complaint' };
  }
  const main = visit.summary?.sections.find((section) => groupIndex(section) === 0);
  return main ? { text: main.body.trim(), source: 'AI summary · Main problem' } : null;
}

export function briefSections(summary: VisitSummary, chiefText?: string) {
  return summary.sections.map((section, index) => {
    const group = groupIndex(section);
    return { ...section, index, group, heading: group > 0 ? groups[group].heading : section.title };
  }).filter(({ group, body }) => group !== 0 || comparable(body) !== comparable(chiefText ?? ''))
    .sort((a, b) => (a.group <= 0 ? groups.length : a.group) - (b.group <= 0 ? groups.length : b.group));
}

const sentences = new Intl.Segmenter(undefined, { granularity: 'sentence' });

/** Pick complete source statements for the glance view. The full brief retains the original Markdown. */
export function glanceLines(body: string, count = 2, limit = 125): string[] {
  const lines = new Set<string>();
  for (const block of body.trim().split(/\r?\n\s*\r?\n/)) {
    const rows = block.split(/\r?\n/);
    const list = rows.every((row) => /^(?:[-*+]|\d+[.)])\s+\S/.test(row));
    if (!block || /(^|\n)\s*(?:[#>|]|```|~~~)|\[.+\]\(/.test(block)) break;
    const statements = list
      ? rows.map((row) => row.replace(/^(?:[-*+]|\d+[.)])\s+/, '').trim())
      : [...sentences.segment(rows.join(' '))].map(({ segment }) => segment.trim());
    const usable = statements.filter(Boolean);
    // Avoid pulling an isolated sentence out of a block that qualifies or contradicts it.
    if (usable.slice(1).some((statement) => /^(?:but|however|although|instead|correction|later (?:denied|clarified|reported))\b/i.test(statement))) {
      break;
    }
    for (const statement of usable) {
      if (statement.length > limit || (!list && usable.length > 1 && /[*_`]/.test(statement))) return [...lines];
      lines.add(statement);
      if (lines.size >= count) return [...lines];
    }
  }
  return [...lines];
}

