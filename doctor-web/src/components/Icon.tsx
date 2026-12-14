import type { SVGProps } from 'react';

const paths = {
  grid: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  history: 'M3 12a9 9 0 1 1 2.6 6.4M3 5v7h7m2-5v5l4 2',
  users: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2m20 0v-2a4 4 0 0 0-3-3.9M13 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0Zm4-4a4 4 0 0 1 0 8',
  template: 'M4 4h16v16H4zM4 9h16M10 9v11',
  message: 'M21 11.5a7.5 7.5 0 0 1-7.5 7.5H5l-3 2 1-5a7.5 7.5 0 0 1 6-12h4.5a7.5 7.5 0 0 1 7.5 7.5ZM8 11h7m-7 4h4',
  logout: 'M10 17l5-5-5-5m5 5H3m10-8h7v16h-7',
  calendar: 'M4 5h16v15H4zM8 3v4m8-4v4M4 10h16',
  arrow: 'M5 12h14m-6-6 6 6-6 6',
  back: 'M19 12H5m6 6-6-6 6-6',
  chevron: 'm9 18 6-6-6-6',
  refresh: 'M20 7v5h-5m-11 5v-5h5m-4-3a8 8 0 0 1 13-3l2 6M4 12l2 6a8 8 0 0 0 13-3',
  check: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Zm-13 0 3 3 5-6',
  clock: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Zm-9-5v5l3 2',
  activity: 'M2 12h5l3-7 4 14 3-7h5',
  search: 'M15.5 15.5 21 21m-3-11a7 7 0 1 1-14 0 7 7 0 0 1 14 0Z',
  file: 'M6 3h8l4 4v14H6zM14 3v5h4M9 12h6m-6 4h6',
  medication: 'M8 4h8v4H8zM8 8l-2 3v8a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2v-8l-2-3m-4 4v5m-2.5-2.5h5',
  alert: 'M12 3 2 20h20L12 3Zm0 6v4m0 3v.1',
  plus: 'M12 4v16M4 12h16',
  close: 'M6 6l12 12M18 6 6 18',
  target: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Zm-4 0a5 5 0 1 1-10 0 5 5 0 0 1 10 0Zm-5 0h.01',
  flask: 'M9 3h6m-5 0v6l-5 8a2 2 0 0 0 1.7 3h10.6a2 2 0 0 0 1.7-3l-5-8V3m-6 11h8',
  link: 'M10 13a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1.5 1.5m2.5 5.5a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1.5-1.5',
} satisfies Record<string, string>;

export type IconName = keyof typeof paths;

export default function Icon({ name, ...props }: SVGProps<SVGSVGElement> & { name: IconName }) {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7"
      strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" {...props}>
      <path d={paths[name]} />
    </svg>
  );
}
