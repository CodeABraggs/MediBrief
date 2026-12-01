type Section = { title: string; body: string };
type SectionKind = 'complaint' | 'history' | 'findings' | 'medicine' | 'allergy' | 'clarify' | 'other';
function sectionKind(title: string): SectionKind {
  if (/clarif|unsure|uncertain|follow.up/i.test(title)) return 'clarify';
  if (/allerg/i.test(title)) return 'allergy';
  if (/medication|medicines|prescription/i.test(title)) return 'medicine';
  if (/report|finding|laboratory|investigation/i.test(title)) return 'findings';
  if (/complaint|main problem/i.test(title)) return 'complaint';
  if (/history|symptoms/i.test(title)) return 'history';
  return 'other';
}

function cleanTitle(title: string) {
  return title.trim().replace(/^\d+[.)]\s+/, '').replace(/^\*\*(.+)\*\*:?$/, '$1').replace(/:$/, '');
}

const legacyLabels = /^(?:symptoms|main problem|lab reports|health history|chief complaint|history and current symptoms|history of (?:the )?present illness|report summary|key (?:report )?findings|current medications?|medications?|allergies|relevant past history|needs clarification|points (?:to clarify|the patient was unsure about.*))$/i;

/** Older summaries are kept verbatim in the case log. Recover their section boundaries for display. */
export function summarySections(text: string): Section[] {
  const lines = text.replace(/\r\n/g, '\n').split('\n');
  const headings: { index: number; level: number; title: string }[] = [];
  let fence = '';

  lines.forEach((line, index) => {
    const fenceMark = /^ {0,3}(`{3,}|~{3,})/.exec(line)?.[1];
    if (fenceMark) {
      if (!fence) fence = fenceMark;
      else if (fenceMark[0] === fence[0] && fenceMark.length >= fence.length && line.trim() === fenceMark) fence = '';
      return;
    }
    if (fence) return;

    const heading = /^ {0,3}(#{1,6})\s+(.+?)\s*#*\s*$/.exec(line);
    if (heading) {
      headings.push({ index, level: heading[1].length, title: cleanTitle(heading[2]) });
      return;
    }

    const label = /^(?:\d+[.)]\s+(.+)|\*\*(.+?)\*\*:?)\s*$/.exec(line);
    if (label) {
      const title = cleanTitle(label[1] ?? label[2]);
      if (legacyLabels.test(title)) headings.push({ index, level: 0, title });
    }
  });

  const hasSections = headings.some(({ level }) => level !== 1);
  const documentTitle = hasSections && headings[0]?.level === 1 && sectionKind(headings[0].title) === 'other'
    ? headings[0] : undefined;
  const candidates = headings.filter((heading) => heading !== documentTitle);
  const level = candidates.reduce((lowest, heading) => heading.level ? Math.min(lowest, heading.level) : lowest, Infinity);
  const boundaries = candidates.filter((heading) => level === Infinity || heading.level === level);
  if (!boundaries.length) return [{ title: 'Summary', body: text }];

  const preamble = lines.slice(0, boundaries[0].index).filter((_, index) => index !== documentTitle?.index).join('\n').trim();
  const sections = boundaries.map(({ index, title }, i) => ({
    title, body: lines.slice(index + 1, boundaries[i + 1]?.index).join('\n').trim(),
  }));
  return preamble ? [{ title: documentTitle?.title ?? 'Overview', body: preamble }, ...sections] : sections;
}
