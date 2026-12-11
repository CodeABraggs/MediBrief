import type { Element, Root, Text } from 'hast';
import { Link, useLocation } from 'react-router-dom';
import { patientAnswers } from '../patientResponses';
import type { ReportDetail, VisitDetail } from '../types';
import Markdown from './Markdown';

function normalizeLabel(label: string) {
  return label.toLowerCase().replace(/[_-]+/g, ' ').trim();
}

function citedReport(label: string, reports: ReportDetail[]) {
  const parts = label.split(/,\s*/);
  const dateText = parts.at(-1)?.trim() ?? '';
  const id = /^#(\d+)(?:\s|,|$)/.exec(label)?.[1];
  if (id) return reports.find((report) => report.id === Number(id));
  const parsedDate = /^(?:\d{4}-\d{2}-\d{2}|\d{1,2}[- ](?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[- ]\d{4})$/i
    .test(dateText) ? Date.parse(dateText + ' UTC') : NaN;
  const timestamp = Number.isFinite(parsedDate) ? new Date(parsedDate).toISOString().slice(0, 10) : null;
  if (timestamp) parts.pop();
  const term = normalizeLabel(parts.join(', '));
  const matches = reports.filter((report) => {
    if (timestamp && report.reportDate !== timestamp) return false;
    const filename = normalizeLabel(report.originalFilename);
    const reportType = normalizeLabel(report.reportType ?? '');
    const tests = [...(report.extractedText ?? '').matchAll(/^-\s+([^:\n]+):/gm)]
      .map((match) => normalizeLabel(match[1]));
    return !!term && (term === filename || term === filename.replace(/\.[^.]+$/, '') ||
      term === reportType || tests.includes(term));
  });
  return matches.length === 1 ? matches[0] : undefined;
}

function normalizeLine(line: string) {
  return line.trim().replace(/^[-*\s]+/, '').replace(/\b(\d),(?=\d{3}\b)/g, '$1');
}

function annotateBrief(body: string, warnings: string[]) {
  const lines = body.split(/\r?\n/);
  const checks = warnings.flatMap((warning) => {
    const match = /^Check value: "([^"]+)" in "(.*)" was not found in the attached reports$/.exec(warning);
    if (!match) return [];
    return [{ value: match[1], line: match[2].replace(/\.\.\.$/, ''), truncated: match[2].endsWith('...') }];
  });
  return () => (tree: Root) => {
    function annotateText(node: Text): (Element | Text)[] {
      const sourceLines = lines.slice((node.position?.start.line ?? 1) - 1, node.position?.end.line);
      const relevant = checks.filter(({ line, truncated }) => sourceLines.some((source) =>
        truncated ? normalizeLine(source).startsWith(line) : normalizeLine(source) === line));
      const matches = [...node.value.matchAll(/\[(?:Report:\s*([^\]\n]+)|Answer to Q(\d+))\]/gi)]
        .map((match) => ({ start: match.index, text: match[0], source: match[0] }));
      for (const { value } of relevant) {
        const pattern = value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
          .replace(/(\d)(?=\d{3}\b)/g, '$1,?');
        for (const match of node.value.matchAll(new RegExp('(?<![\\d.])' + pattern + '(?!\\w)', 'gi'))) {
          if (matches.some(({ start, text }) => match.index < start + text.length &&
            match.index + match[0].length > start)) continue;
          matches.push({ start: match.index, text: match[0], source: '' });
        }
      }
      const children: (Element | Text)[] = [];
      let offset = 0;
      for (const { start, text, source } of matches.sort((a, b) => a.start - b.start)) {
        if (start < offset) continue;
        if (start > offset) children.push({ type: 'text', value: node.value.slice(offset, start) });
        children.push({
          type: 'element', tagName: source ? 'span' : 'mark',
          properties: source ? { dataBriefSource: source } : { className: ['brief-value-warning'] },
          children: [{ type: 'text', value: text }],
        });
        offset = start + text.length;
      }
      if (offset < node.value.length) children.push({ type: 'text', value: node.value.slice(offset) });
      return children;
    }

    function walk(parent: Root | Element) {
      for (let i = parent.children.length - 1; i >= 0; i--) {
        const child = parent.children[i];
        if (child.type === 'text') {
          parent.children.splice(i, 1, ...annotateText(child));
        } else if (child.type === 'element' && !['a', 'code', 'pre'].includes(child.tagName)) {
          walk(child);
        }
      }
    }
    walk(tree);
  };
}

export default function BriefMarkdown({ text, visit, onOpenReport }: {
  text: string;
  visit: VisitDetail;
  onOpenReport: (report: ReportDetail) => void;
}) {
  const location = useLocation();
  const responsePath = '/visits/' + visit.visitId;
  const responseState = location.pathname === responsePath ? location.state : { from: location.pathname + location.search };
  return <Markdown text={text} rehypePlugins={[annotateBrief(text, visit.summary?.warnings ?? [])]} components={{
      span({ node, children, ...props }) {
        const source = node?.properties.dataBriefSource;
        if (typeof source !== 'string') return <span {...props}>{children}</span>;
        const reportTag = /^\[Report:\s*(.+)\]$/i.exec(source);
        if (reportTag) {
          const report = citedReport(reportTag[1], visit.reports);
          if (report) return <button type="button" className="brief-source" onClick={() => onOpenReport(report)}
            aria-label={'Open original report: ' + report.originalFilename}>{children}</button>;
          if (!visit.reports.length) return <span>{children}</span>;
          return <Link className="brief-source" state={responseState}
            to={{ pathname: responsePath, search: '?view=reports', hash: '#attached-documents' }}>{children}</Link>;
        }
        const question = Number(/Q(\d+)\]$/i.exec(source)?.[1]);
        const pair = patientAnswers(visit)[question - 1];
        return pair
          ? <Link className="brief-source" state={responseState}
              to={{ pathname: responsePath, search: '?view=responses', hash: '#answer-' + pair.id }}>{children}</Link>
          : <span>{children}</span>;
      },
    }} />;
}
