import { useMemo, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import bodyAnatomy from '../assets/graphite-anatomy-detail.png';
import { reportedDetails, siteName, symptomSites, type Region, type SymptomSite } from '../symptomMap';
import type { VisitDetail } from '../types';
import { visitVitals } from '../visitVitals';
import Icon from './Icon';
import VitalCards from './VitalCards';
import VisitTimeline from './VisitTimeline';

type View = 'front' | 'back';
type Position = readonly [distanceFromCenter: number, height: number];

// Coordinates match the landmarks of each view in the graphite illustration.
const positions: Record<View, Partial<Record<Region, Position>>> = {
  front: {
    head: [0, 4], face: [4, 9], neck: [0, 15.5], shoulder: [13.5, 21],
    chest: [8, 23], abdomen: [6, 36.5], pelvis: [0, 43.5], groin: [0, 47],
    arm: [15.1, 29.3], elbow: [17.7, 34.3], forearm: [21.7, 41], wrist: [25.1, 46.4], hand: [28.1, 51.5],
    hip: [10.4, 44], thigh: [8.6, 55.8], knee: [7.6, 67.3],
    leg: [9, 78.2], ankle: [9.1, 90.5], foot: [9.8, 96.1],
  },
  back: {
    head: [0, 4], neck: [0, 14.9], shoulder: [13.7, 20.6], back: [0, 31],
    arm: [15.2, 29.3], elbow: [17.6, 34.4], forearm: [22.6, 41.2], wrist: [25.8, 46.4], hand: [28.5, 51.7],
    hip: [10.9, 45], thigh: [8.5, 55.8], knee: [8, 68.2],
    leg: [9, 77.4], ankle: [9.1, 90.5], foot: [10.2, 95.4],
  },
};
const pairedRegions = new Set<Region>(['shoulder', 'arm', 'forearm', 'elbow', 'wrist', 'hand', 'hip', 'thigh', 'knee', 'leg', 'ankle', 'foot']);
const backHeights: Record<string, number> = { upper: 24, middle: 31, lower: 39 };
const regionalGlow: Partial<Record<Region, readonly [width: number, height: number]>> = {
  head: [15, 10], face: [12, 8], neck: [13, 7], shoulder: [16, 13], chest: [27, 15],
  abdomen: [27, 15], pelvis: [27, 10], groin: [18, 10], back: [25, 16],
  arm: [11, 16], forearm: [11, 15], hand: [11, 10], hip: [16, 12],
  thigh: [15, 17], leg: [12, 17], foot: [12, 7],
};

function markerPositions(site: SymptomSite, view: View): Position[] {
  const point = positions[view][site.region];
  if (!point) return [];
  const [offset, height] = point;
  const y = site.region === 'back' ? backHeights[site.detail] ?? height : height;
  const left = view === 'front' ? 50 + offset : 50 - offset;
  const right = 100 - left;
  if (!offset) return [[50, y]];
  if (site.side === 'left') return [[left, y]];
  if (site.side === 'right') return [[right, y]];
  if (site.side === 'both' || pairedRegions.has(site.region)) return [[left, y], [right, y]];
  return [[50, y]];
}

export default function VisitOverview({ visit, chief, overview, context }: {
  visit: VisitDetail;
  chief: { text: string; source: string } | null;
  overview: ReactNode;
  context: ReactNode;
}) {
  const sites = useMemo(() => symptomSites(visit, chief), [visit, chief]);
  const vitals = useMemo(() => visitVitals(visit).filter(({ id, readings }) => id !== 'age' && readings.length > 0), [visit]);
  const [view, setView] = useState<View | null>(null);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [focused, setFocused] = useState(false);
  const [allSites, setAllSites] = useState(false);
  const sourceDetails = useRef<HTMLDetailsElement>(null);
  const selected = sites.find(({ id }) => id === selectedId) ?? sites[0];
  const evidence = selected?.evidence.find(({ chief }) => !chief) ?? selected?.evidence[0];
  const details = useMemo(() => selected ? reportedDetails(selected) : [], [selected]);
  const currentView = view ?? (selected?.region === 'back' ? 'back' : 'front');
  const selectedPositions = selected ? markerPositions(selected, currentView) : [];
  const target = selectedPositions[0];
  const zoomed = focused && !!target;
  const zoomOrigin = target && `${selectedPositions.length === 1 ? target[0] : 50}% ${target[1]}%`;
  const visibleSites = zoomed && selected ? [selected] : sites;
  const listLimit = 4;
  const listedSites = allSites ? sites : sites.slice(0, listLimit);
  if (!allSites && selected && !listedSites.includes(selected)) listedSites[listLimit - 1] = selected;
  const markerPoints = visibleSites.flatMap((site) => markerPositions(site, currentView).map(([x, y], index) =>
    ({ id: `${site.id}-${index}`, site, x, y })));
  const selectedMarker = selected && markerPoints.find(({ site }) => site.id === selected.id);
  const leader = selectedMarker && !zoomed ? {
    x: selectedMarker.x < 48 ? 16 : 84, y: Math.min(85, Math.max(15, selectedMarker.y - 8)),
  } : null;
  const labeledMarkers: { point: (typeof markerPoints)[number]; x: number; y: number }[] = [];
  if (!zoomed) {
    for (const point of markerPoints) {
      if (point.site.id === selected?.id || labeledMarkers.some(({ point: other }) => other.site.id === point.site.id)) continue;
      const x = point.x < 48 ? 16 : 84;
      const y = Math.min(90, Math.max(10, point.y - 5));
      if ((leader?.x === x && Math.abs(y - leader.y) < 23) ||
        labeledMarkers.some((other) => other.x === x && Math.abs(y - other.y) < 10)) continue;
      labeledMarkers.push({ point, x, y });
      if (labeledMarkers.length === 3) break;
    }
  }

  function select(site: SymptomSite) {
    setSelectedId(site.id);
    if (!listedSites.some(({ id }) => id === site.id)) setAllSites(true);
    if (!positions[currentView][site.region]) setView(currentView === 'front' ? 'back' : 'front');
  }

  function openSource() {
    if (!sourceDetails.current) return;
    sourceDetails.current.open = true;
    sourceDetails.current.querySelector('summary')?.focus();
  }

  return (
    <div className="visit-review">
      <div className="visit-review-primary">
        {overview}
        {vitals.length > 0 ? <details className="map-support" open>
          <summary>Patient-reported vitals</summary>
          <VitalCards cards={vitals} />
        </details> : <p className="muted small">No vitals reported.</p>}
      </div>
      <section className="visit-anatomy symptom-map" id="symptom-map" tabIndex={-1} aria-label="Symptom map">
        <div className="body-stage">
          <div className="body-portrait">
          <div className={`body-figure body-figure-${currentView}`}>
            <div className={`body-figure-layer${zoomed ? ' body-figure-layer-focused' : ''}`}
              style={{ transformOrigin: zoomOrigin }}>
              <img src={bodyAnatomy} alt="" draggable={false} />
              <div className="body-regions" aria-hidden="true" style={{ maskImage: `url("${bodyAnatomy}")` }}>
                {markerPoints.map(({ id, site, x, y }) => {
                  const [width, height] = regionalGlow[site.region] ?? [13, 10];
                  return <span key={id} className={`body-region${site.primary ? ' body-region-primary' : ''}`}
                    style={{ left: `${x}%`, top: `${y}%`, width: `${width}%`, height: `${height}%` }} />;
                })}
              </div>
              {leader && selectedMarker && (
                <div className={`body-annotation${selected?.primary ? ' body-annotation-primary' : ''}`} aria-hidden="true">
                  <svg viewBox="0 0 100 100" preserveAspectRatio="none">
                    <line x1={selectedMarker.x} y1={selectedMarker.y} x2={leader.x} y2={leader.y}
                      vectorEffect="non-scaling-stroke" />
                  </svg>
                  <span style={{ left: `${leader.x}%`, top: `${leader.y}%` }}><Icon name="body" /></span>
                </div>
              )}
              {labeledMarkers.length > 0 && (
                <svg className="body-annotation body-secondary-lines" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
                  {labeledMarkers.map(({ point, x, y }) => (
                    <line key={point.id} x1={point.x} y1={point.y} x2={x} y2={y} vectorEffect="non-scaling-stroke" />
                  ))}
                </svg>
              )}
              {markerPoints.map(({ id, site, x, y }) => (
                <button key={id} type="button"
                  className={`body-marker ${site.primary ? 'body-marker-primary' : ''} ${site.side === 'unspecified' && pairedRegions.has(site.region) ? 'body-marker-unspecified' : ''}`}
                  style={{ left: `${x}%`, top: `${y}%` }}
                  aria-label={`${siteName(site)}${site.side === 'unspecified' && pairedRegions.has(site.region) ? ', side unspecified' : ''}`}
                  aria-description={site.primary ? 'Chief complaint location' : undefined}
                  aria-pressed={selected?.id === site.id} title={siteName(site)}
                  onClick={() => select(site)}><span /></button>
              ))}
            </div>
            <span className="body-side body-side-left" aria-hidden="true">{currentView === 'front' ? 'R' : 'L'}</span>
            <span className="body-side body-side-right" aria-hidden="true">{currentView === 'front' ? 'L' : 'R'}</span>
          </div>
          {labeledMarkers.map(({ point, x, y }) => (
            <button key={point.id} type="button" className={`body-site-label body-site-label-${x < 50 ? 'left' : 'right'}`}
              style={{ left: `${x}%`, top: `${y}%` }} onClick={() => select(point.site)}>
              <strong>{point.site.symptoms.join(', ') || siteName(point.site)}</strong>
              {point.site.symptoms.length > 0 && <small>{siteName(point.site)}</small>}
            </button>
          ))}
          {selected && (
            <section className={`body-callout${leader ? ` body-callout-anchored body-callout-${leader.x < 50 ? 'left' : 'right'}` : ''}${selected.primary ? ' body-callout-primary' : ''}`}
              style={leader ? { '--callout-x': `${leader.x}%`, '--callout-y': `${leader.y}%` } as CSSProperties : undefined}
              aria-label="Selected symptom location" aria-live="polite">
              <strong>{siteName(selected)}</strong>
              {selected.symptoms.length > 0 && <p className="body-callout-symptom">{selected.symptoms.join(', ')}</p>}
              {details.length > 0 && <dl className="body-reported-details">
                {details.map(({ label, text }) => <div key={label}><dt>{label}</dt><dd>{text}</dd></div>)}
              </dl>}
              {evidence && (
                <>
                  <small>{details.length > 0 ? 'Patient-reported' : evidence.label}</small>
                  {selected.symptoms.length === 0 && details.length === 0 && evidence.quote.length <= 125 && <p>“{evidence.quote}”</p>}
                  <button type="button" className="text-action" aria-controls="body-source-wording" onClick={openSource}>
                    {evidence.label === 'Chief complaint' ? 'View source' : 'Full wording'}
                  </button>
                </>
              )}
            </section>
          )}
          </div>
          <div className="body-views" role="group" aria-label="Body view">
            {(['front', 'back'] as const).map((side) =>
              <button key={side} type="button" aria-pressed={currentView === side}
                onClick={() => { setView(side); setFocused(false); }}>
                {side === 'front' ? 'Front' : 'Back'}
              </button>)}
            {target && <button type="button" className="body-focus" aria-pressed={zoomed}
              onClick={() => setFocused((value) => !value)}>Focus</button>}
          </div>
        </div>
      </section>
      <div className="visit-review-context">
        <section className="body-details" aria-labelledby="body-locations">
          <h2 id="body-locations">Reported locations</h2>
          {selected ? (
            <>
              <div className="body-sites" role="group" aria-label="Select a reported location">
                {listedSites.map((site) => {
                  const duration = reportedDetails(site).find(({ label }) => label === 'Duration');
                  const wording = site.evidence.find(({ chief }) => !chief)?.quote;
                  return <button key={site.id} type="button" aria-pressed={selected.id === site.id} onClick={() => select(site)}>
                    <span className={`site-dot${site.primary ? ' site-dot-primary' : ''}`} aria-hidden="true" />
                    <span className="site-description">
                      <strong>{siteName(site)}</strong>
                      {site.symptoms.length > 0 && <small>{site.symptoms.join(', ')}</small>}
                      {wording && <q>{wording}</q>}
                      {duration && <small>{duration.label} · {duration.text}</small>}
                    </span>
                  </button>;
                })}
              </div>
              {sites.length > listLimit && (
                <button type="button" className="text-action" aria-expanded={allSites} onClick={() => setAllSites(!allSites)}>
                  {allSites ? 'Show fewer' : `Show ${sites.length - listLimit} more`}
                </button>
              )}
              {selected.side === 'unspecified' && pairedRegions.has(selected.region) && <p className="body-location-note">Side unspecified</p>}
              {!target && <p className="body-location-note">This location is on the {currentView === 'front' ? 'back' : 'front'} view.</p>}
              <details key={selected.id} id="body-source-wording" ref={sourceDetails} className="body-evidence">
                <summary aria-label={`Source for ${siteName(selected)}`}>View source wording</summary>
                {selected.evidence.map(({ label, quote, question }, index) => (
                  <blockquote key={index}>
                    <cite>{label}</cite>
                    {question && <small>{question}</small>}
                    <p>“{quote}”</p>
                  </blockquote>
                ))}
              </details>
            </>
          ) : <p className="body-location-note">No specific location reported.</p>}
        </section>
        <VisitTimeline visit={visit} mappedSites={sites} compact />
        {context && <details className="map-support">
          <summary>Clinical context</summary>
          {context}
        </details>}
      </div>
    </div>
  );
}

