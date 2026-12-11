import ReactMarkdown, { type Options } from 'react-markdown';
import remarkGfm from 'remark-gfm';

/** Renders AI-written markdown. Raw HTML in the text is NOT rendered (safe by default). */
export default function Markdown({ text, components, rehypePlugins }: {
  text: string;
  components?: Options['components'];
  rehypePlugins?: Options['rehypePlugins'];
}) {
  return (
    <div className="markdown">
      <ReactMarkdown remarkPlugins={[remarkGfm]} rehypePlugins={rehypePlugins} components={components}
        disallowedElements={['a', 'img']} unwrapDisallowed>{text}</ReactMarkdown>
    </div>
  );
}
