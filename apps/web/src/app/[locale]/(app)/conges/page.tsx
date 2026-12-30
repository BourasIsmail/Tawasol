'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { fmtDate } from '@/lib/format';
import { Card, Empty, ErrorBox, Loading, Page, Pill } from '@/components/ui';

interface Lib { code: string; fr?: string; ar?: string }
interface Conge { id: number; type: Lib | null; statut: Lib | null; dateDebut?: string; dateFin?: string; nombreJours?: number; numeroDemande?: string; remplacant?: { nomFr: string; nomAr: string } | null }

/** Mes congés, lus en direct dans Suivi RH : rien n'est copié ici. */
export default function Conges() {
  const t = useTranslations();
  const locale = useLocale();
  const q = useQuery({ queryKey: ['mes-conges'], queryFn: () => api<{ elements: Conge[] }>('me/conges') });
  const lib = (l: Lib | null | undefined) => (l ? (locale === 'ar' ? l.ar : l.fr) ?? l.code : '');
  const tone = (c?: string) => (c === 'finalized' ? 'approuvee' : c === 'cancelled' ? 'annulee' : 'soumise');
  return (
    <Page title={t('sr.congesTitle')} sub={t('sr.source')}>
      {q.isLoading && <Loading />}
      {q.error && <ErrorBox error={q.error} onRetry={() => q.refetch()} />}
      {q.data && (q.data.elements.length === 0 ? <Card><Empty title={t('sr.congesEmpty')} /></Card> : (
        <Card flush>
          <div className="scroll">
            <table className="tbl">
              <thead><tr><th>{t('col.type')}</th><th>{t('col.period')}</th><th className="num">{t('col.duration')}</th><th>{t('col.status')}</th></tr></thead>
              <tbody>{q.data.elements.map((c) => (
                <tr key={c.id}>
                  <td><b>{lib(c.type)}</b>{c.remplacant && <small className="muted" style={{ display: 'block' }}>{t('sr.replacedBy')} {locale === 'ar' ? c.remplacant.nomAr : c.remplacant.nomFr}</small>}</td>
                  <td>{c.dateDebut ? fmtDate(locale, c.dateDebut) : '—'} → {c.dateFin ? fmtDate(locale, c.dateFin) : '—'}</td>
                  <td className="num">{c.nombreJours != null ? t('common.days', { n: c.nombreJours }) : '—'}</td>
                  <td><Pill status={tone(c.statut?.code)} label={lib(c.statut)} /></td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        </Card>
      ))}
    </Page>
  );
}
