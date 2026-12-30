'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { fmtDate } from '@/lib/format';
import { Icon } from '@/components/Icon';
import { Card, Empty, ErrorBox, Loading, Page, Row } from '@/components/ui';

interface Note { annee: number; note: number; appreciation?: string; dateValidation?: string }

export default function NotePage() {
  const t = useTranslations();
  const locale = useLocale();
  const q = useQuery({ queryKey: ['notes'], queryFn: () => api<Note[]>('me/notes') });
  if (q.isLoading) return <Loading />;
  if (q.error) return <ErrorBox error={q.error} onRetry={() => q.refetch()} />;
  const [last, ...older] = q.data ?? [];
  if (!last) return <Page title={t('note.title')}><Card><Empty title={t('note.none')} /></Card></Page>;
  const fr = (n: number) => String(n).replace('.', ',');
  return (
    <Page title={`${t('note.title')} ${last.annee}`}>
      <div className="g2">
        <Card>
          <div style={{ display: 'flex', alignItems: 'baseline', gap: 8 }}><b style={{ fontSize: 40 }}>{fr(last.note)}</b><span className="muted">/ 20</span><span className="pill ok"><Icon name="check" />{t('note.published')}</span></div>
          <dl className="kv">
            <div><dt>{t('note.appreciation')}</dt><dd>{last.appreciation ?? '—'}</dd></div>
            {last.dateValidation && <div><dt>{t('note.validatedOn')}</dt><dd className="mono">{fmtDate(locale, last.dateValidation)}</dd></div>}
          </dl>
        </Card>
      </div>
      {older.length > 0 && <Card title={t('note.prevYears')} flush>{older.map((n) => <Row key={n.annee} main={String(n.annee)} sub={n.appreciation} right={<b className="mono">{fr(n.note)} / 20</b>} />)}</Card>}
    </Page>
  );
}
