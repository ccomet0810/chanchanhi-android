import { readFileSync } from 'node:fs';
import { BridgeError } from './protocol.mjs';

let cached;
const normalize = text => text.normalize('NFKC').toLowerCase();
const words = text => [...new Set(normalize(text).match(/[a-z][a-z0-9_-]+|[가-힣]{2,}|\d+(?:\.\d+)?/g) ?? [])];

export function selectStudyNotes(markdown, query, maxCharacters = 16_000) {
  const chunks = [];
  let chapter = '', title = '', body = [];
  const flush = () => {
    const text = [chapter, title, ...body].filter(Boolean).join('\n').trim();
    if (text) chunks.push({ text, title: normalize(chapter + ' ' + title), normalized: normalize(text) });
    body = [];
  };
  for (const line of markdown.split('\n')) {
    if (/^## /.test(line)) { flush(); chapter = line; title = ''; }
    else if (/^### /.test(line)) { flush(); title = line; }
    else {
      body.push(line);
      if (body.join('\n').length > 3200) flush();
    }
  }
  flush();
  const terms = words(query).slice(0, 250);
  // Match Korean inflections with short substrings as well as exact course terminology.
  const keys = new Map();
  for (const term of terms) {
    keys.set(term, 1);
    if (/^[가-힣]+$/.test(term) && term.length > 2) {
      for (let i = 0; i < term.length - 1; i++) if (!keys.has(term.slice(i, i + 2))) keys.set(term.slice(i, i + 2), 0.2);
    }
  }
  const scores = chunks.map((chunk, index) => ({ ...chunk, index, score: 0 }));
  for (const [term, weight] of keys) {
    const matches = scores.filter(chunk => chunk.normalized.includes(term));
    const rarity = Math.log(1 + chunks.length / (1 + matches.length));
    for (const chunk of matches) chunk.score += weight * rarity * (chunk.title.includes(term) ? 3 : 1);
  }
  const selected = scores.filter(chunk => chunk.score > 0).sort((a, b) => b.score - a.score || a.index - b.index);
  let context = '';
  for (const chunk of selected.slice(0, 8)) {
    const addition = '\n\n---\n' + chunk.text;
    if (context.length + addition.length <= maxCharacters) context += addition;
  }
  return context.trim();
}

export function loadStudyContext(query, budget = 16_000) {
  if (cached === undefined) {
    try {
      cached = readFileSync(new URL('./study-notes/software-engineering.md', import.meta.url), 'utf8');
      if (cached.length < 100 || cached.length > 200_000) throw new Error();
    } catch { cached = undefined; throw new BridgeError('study_unavailable', '서버의 소프트웨어공학 정리 파일을 읽지 못했습니다.', 503); }
  }
  const context = selectStudyNotes(cached, query, budget);
  if (!context) throw new BridgeError('study_no_match', '문제와 관련된 강의 자료를 찾지 못했습니다. 문제를 확대하고 다시 시도해주세요.', 422);
  return context;
}
