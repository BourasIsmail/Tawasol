'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { fmtDate } from '@/lib/format';
import { Card, Empty, ErrorBox, Loading, Page, Pill, Row } from '@/components/ui';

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
          {q.data.elements.map((c) => (
            <Row key={c.id}
              main={lib(c.type)}
              sub={`${c.dateDebut ? fmtDate(locale, c.dateDebut) : '—'} → ${c.dateFin ? fmtDate(locale, c.dateFin) : '—'}${c.nombreJours != null ? ` · ${t('common.days', { n: c.nombreJours })}` : ''}${c.remplacant ? ` · ${t('sr.replacedBy')} ${locale === 'ar' ? c.remplacant.nomAr : c.remplacant.nomFr}` : ''}`}
              right={<Pill status={tone(c.statut?.code)} label={lib(c.statut)} />} />
          ))}
        </Card>
      ))}
    </Page>
  );
}
