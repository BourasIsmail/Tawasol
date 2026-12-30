'use client';

import { useLocale, useTranslations } from 'next-intl';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { fmtDate, fmtMoney } from '@/lib/format';
import { Card, Empty, ErrorBox, Loading, Page, Pill, Row } from '@/components/ui';

interface Lib { code: string; fr?: string; ar?: string }
interface Dep { id: number; objet?: string; dateDepart?: string; dateRetour?: string | null; numeroOrdreMission?: string; statut: Lib | null; depart: Lib | null; arrivee: Lib | null; montantTotal?: number | null }

/** Mes déplacements, lus en direct dans Suivi RH. Les horaires sont ceux du Maroc, affichés tels quels (sans conversion de fuseau). */
export default function Deplacements() {
  const t = useTranslations();
  const locale = useLocale();
  const q = useQuery({ queryKey: ['mes-deplacements'], queryFn: () => api<{ elements: Dep[] }>('me/deplacements') });
  const lib = (l: Lib | null | undefined) => (l ? (locale === 'ar' ? l.ar : l.fr) ?? l.code : '');
  const day = (s?: string | null) => (s ? fmtDate(locale, s.slice(0, 10)) : '—');
  const tone = (c?: string) => (c === 'paid' ? 'payee' : c === 'finalized' ? 'approuvee' : c === 'cancelled' ? 'annulee' : 'soumise');
  return (
    <Page title={t('sr.depTitle')} sub={t('sr.source')}>
      {q.isLoading && <Loading />}
      {q.error && <ErrorBox error={q.error} onRetry={() => q.refetch()} />}
      {q.data && (q.data.elements.length === 0 ? <Card><Empty title={t('sr.depEmpty')} /></Card> : (
        <Card flush>
          {q.data.elements.map((d) => (
            <Row key={d.id}
              main={`${d.numeroOrdreMission ? `${d.numeroOrdreMission} · ` : ''}${d.objet ?? ''}`}
              sub={`${day(d.dateDepart)} → ${day(d.dateRetour)} · ${lib(d.depart)} → ${lib(d.arrivee)}`}
              right={<>{d.montantTotal != null && <b className="mono">{fmtMoney(locale, Number(d.montantTotal))} {t('common.mad')}</b>}<Pill status={tone(d.statut?.code)} label={lib(d.statut)} /></>} />
          ))}
        </Card>
      ))}
    </Page>
  );
}
