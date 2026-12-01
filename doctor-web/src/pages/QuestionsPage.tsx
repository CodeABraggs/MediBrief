import { useEffect, useMemo, useState } from 'react';
import type { FormEvent } from 'react';
import { api } from '../api';
import Icon from '../components/Icon';
import type { DoctorQuestion, QuestionCategory } from '../types';

/**
 * The doctor's own follow-up questions, by category. The Follow-up Agent asks the questions of
 * the visit's category and the "General" ones first (unless already answered), then whatever else
 * it needs, like a doctor taking a history.
 */
export default function QuestionsPage() {
  const [categories, setCategories] = useState<QuestionCategory[]>([]);
  const [questions, setQuestions] = useState<DoctorQuestion[] | null>(null);
  const [filter, setFilter] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    Promise.all([api.questionCategories(), api.questions()])
      .then(([c, q]) => {
        setCategories(c);
        setQuestions(q);
      })
      .catch((err) => setError(err.message));
  }, []);

  const byCategory = useMemo(() => {
    const groups = new Map<string, DoctorQuestion[]>();
    for (const c of categories) groups.set(c.id, []);
    for (const q of questions ?? []) groups.get(q.category)?.push(q);
    return groups;
  }, [categories, questions]);

  const run = async (action: () => Promise<void>, done: string) => {
    setError(null);
    setNotice(null);
    try {
      await action();
      setNotice(done);
      return true;
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Something went wrong');
      return false;
    }
  };

  const add = (category: string, text: string) =>
    run(async () => {
      const q = await api.addQuestion(category, text);
      setQuestions((list) => [...(list ?? []), q]);
    }, 'Question added.');

  const update = (id: number, category: string, text: string) =>
    run(async () => {
      const q = await api.updateQuestion(id, category, text);
      setQuestions((list) => (list ?? []).map((x) => (x.id === id ? q : x)));
    }, 'Question saved.');

  const remove = (q: DoctorQuestion) => {
    if (!window.confirm(`Delete this question?\n\n“${q.text}”`)) return;
    run(async () => {
      await api.deleteQuestion(q.id);
      setQuestions((list) => (list ?? []).filter((x) => x.id !== q.id));
    }, 'Question deleted.');
  };

  const shown = categories.filter((c) => !filter || c.id === filter);

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Follow-up questions</h1>
          <p className="muted page-intro">
            Manage the questions the AI prioritizes during intake. General questions can apply to any visit.
          </p>
        </div>
      </div>

      {error && <div className="alert alert-error" role="alert">{error}</div>}
      {notice && <div className="alert alert-ok" role="status">{notice}</div>}

      <div className="questions-layout">
        <aside className="questions-side">
          <AddQuestionForm categories={categories} onAdd={add} defaultCategory={filter || 'general'} />
          <nav className="card chip-list" aria-label="Filter by category">
            <button aria-pressed={!filter} className={filter === '' ? 'chip on' : 'chip'} onClick={() => setFilter('')}>
              All <span className="count">{questions?.length ?? 0}</span>
            </button>
            {categories.map((c) => (
              <button key={c.id} aria-pressed={filter === c.id} className={filter === c.id ? 'chip on' : 'chip'} onClick={() => setFilter(c.id)}>
                {c.title} <span className="count">{byCategory.get(c.id)?.length ?? 0}</span>
              </button>
            ))}
          </nav>
        </aside>

        <section className="questions-main" aria-label="Saved questions">
          {questions == null && !error && <p className="muted">Loading…</p>}
          {shown.map((c) => {
            const list = byCategory.get(c.id) ?? [];
            if (!filter && list.length === 0) return null;
            return (
              <div key={c.id} className="card question-group">
                <div className="question-group-head">
                  <span className="icon-tile violet"><Icon name="message" /></span>
                  <div><h2>{c.title}</h2><span className="muted small">{c.hint}</span></div>
                </div>
                {list.length === 0 && <p className="muted small">No questions in this category yet.</p>}
                <ol className="question-list">
                  {list.map((q) => (
                    <QuestionRow key={q.id} question={q} categories={categories}
                                 onSave={(category, text) => update(q.id, category, text)}
                                 onDelete={() => remove(q)} />
                  ))}
                </ol>
              </div>
            );
          })}
          {questions != null && questions.length === 0 && !filter && (
            <div className="card empty">You have no questions yet.</div>
          )}
        </section>
      </div>
    </>
  );
}

function AddQuestionForm({ categories, onAdd, defaultCategory }: {
  categories: QuestionCategory[];
  onAdd: (category: string, text: string) => Promise<boolean>;
  defaultCategory: string;
}) {
  const [category, setCategory] = useState(defaultCategory);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => setCategory(defaultCategory), [defaultCategory]);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    const saved = await onAdd(category, text);
    setBusy(false);
    if (saved) setText('');
  };

  return (
    <form className="card card-pad add-question" onSubmit={submit}>
      <div className="row gap"><span className="icon-tile violet"><Icon name="plus" /></span><h2>Add a question</h2></div>
      <label>
        Category
        <select value={category} onChange={(e) => setCategory(e.target.value)}>
          {categories.map((c) => <option key={c.id} value={c.id}>{c.title}</option>)}
        </select>
      </label>
      <label>
        Question
        <textarea rows={3} maxLength={300} value={text} onChange={(e) => setText(e.target.value)}
                  placeholder="e.g. Do you shiver when the fever comes?" />
      </label>
      <span className="muted small">Write it as you would ask the patient. {300 - text.length} characters left.</span>
      <button className="btn btn-primary" disabled={busy || categories.length === 0 || text.trim().length < 5}>
        {busy ? 'Adding…' : 'Add question'}
      </button>
    </form>
  );
}

function QuestionRow({ question, categories, onSave, onDelete }: {
  question: DoctorQuestion;
  categories: QuestionCategory[];
  onSave: (category: string, text: string) => Promise<boolean>;
  onDelete: () => void;
}) {
  const [editing, setEditing] = useState(false);
  const [category, setCategory] = useState(question.category);
  const [text, setText] = useState(question.text);
  const [saving, setSaving] = useState(false);

  async function save() {
    setSaving(true);
    const saved = await onSave(category, text);
    setSaving(false);
    if (saved) setEditing(false);
  }

  if (!editing) {
    return (
      <li className="question-row">
        <span className="question-text">{question.text}</span>
        <span className="question-actions">
          <button className="btn btn-ghost small" onClick={() => setEditing(true)}>Edit</button>
          <button className="btn btn-ghost small danger" onClick={onDelete}>Delete</button>
        </span>
      </li>
    );
  }
  return (
    <li className="question-row editing">
      <textarea rows={2} maxLength={300} value={text} onChange={(e) => setText(e.target.value)} aria-label="Question" />
      <div className="row gap wrap">
        <select value={category} onChange={(e) => setCategory(e.target.value)} aria-label="Category">
          {categories.map((c) => <option key={c.id} value={c.id}>{c.title}</option>)}
        </select>
        <span className="spacer" />
        <button className="btn" disabled={saving} onClick={() => { setEditing(false); setText(question.text); setCategory(question.category); }}>
          Cancel
        </button>
        <button className="btn btn-primary" disabled={saving || text.trim().length < 5} onClick={save}>
          {saving ? 'Saving…' : 'Save'}
        </button>
      </div>
    </li>
  );
}
