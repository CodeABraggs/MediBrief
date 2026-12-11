import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';

/** Renders AI-written markdown. Raw HTML in the text is NOT rendered (safe by default). */
export default function Markdown({ text }: { text: string }) {
  return (
    <div className="markdown">
      <ReactMarkdown remarkPlugins={[remarkGfm]} disallowedElements={['a', 'img']} unwrapDisallowed>{text}</ReactMarkdown>
    </div>
  );
}
