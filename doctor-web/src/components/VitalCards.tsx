import type { visitVitals } from '../visitVitals';
import Icon, { type IconName } from './Icon';

const vitalIcons: Record<ReturnType<typeof visitVitals>[number]['id'], IconName> = {
  pulse: 'activity', pressure: 'activity', oxygen: 'wind', temperature: 'thermometer',
  breathing: 'wind', height: 'body', weight: 'body', age: 'calendar',
};

export default function VitalCards({ cards }: { cards: ReturnType<typeof visitVitals> }) {
  return (
    <div className="vital-cards" role="group" aria-label="Patient measurements and profile">
      {cards.map(({ id, label, readings }) => (
        <article className="vital-card" key={id} data-recorded={readings.length > 0}>
          <h2><Icon name={vitalIcons[id]} /> {label}</h2>
          {readings.length === 1 && (
            <p className="vital-value"><strong>{readings[0].number}</strong>{readings[0].unit && <span>{readings[0].unit}</span>}</p>
          )}
          {!readings.length && <p className="vital-missing">Not recorded</p>}
          {readings.length > 1 && <p className="vital-missing">Multiple reported readings</p>}
          {id === 'age' && readings.length > 0 && <p className="vital-missing">{readings[0].source}</p>}
          {id !== 'age' && readings.length > 0 && (
            <details className="vital-source">
              <summary>{readings.length === 1 ? 'Patient-reported' : 'View readings'}</summary>
              {readings.map(({ number, unit, quote, source }) => (
                <blockquote key={number + unit}>
                  {readings.length > 1 && <strong>{number} {unit}</strong>}
                  <cite>{source}</cite>
                  “{quote}”
                </blockquote>
              ))}
            </details>
          )}
        </article>
      ))}
    </div>
  );
}
