'use client';

import { useState } from 'react';
import { useLocale, useTranslations } from 'next-intl';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { fmtDate, fmtMoney } from '@/lib/format';
import { Card, Empty, ErrorBox, Loading, MASK, Page, Pill, Reveal } from '@/components/ui';

interface Lib { code: string; fr?: string; ar?: string }
interface Dep { id: number; objet?: string; dateDepart?: string; dateRetour?: string | null; numeroOrdreMission?: string; statut: Lib | null; depart: Lib | null; arrivee: Lib | null; montantTotal?: number | null }

/** Mes déplacements, lus en direct dans Suivi RH. Les horaires sont ceux du Maroc, affichés tels quels (sans conversion de fuseau). */
export default function Deplacements() {
  const t = useTranslations();
  const locale = useLocale();
  const [show, setShow] = useState(false);
  const q = useQuery({ queryKey: ['mes-deplacements'], queryFn: () => api<{ elements: Dep[] }>('me/deplacements') });
  const lib = (l: Lib | null | undefined) => (l ? (locale === 'ar' ? l.ar : l.fr) ?? l.code : '');
  const day = (s?: string | null) => (s ? fmtDate(locale, s.slice(0, 10)) : '—');
  const tone = (c?: string) => (c === 'paid' ? 'payee' : c === 'finalized' ? 'approuvee' : c === 'cancelled' ? 'annulee' : 'soumise');
  const money = (n: number) => (show ? `${fmtMoney(locale, n)} ${t('common.mad')}` : `${MASK} ${t('common.mad')}`);
  return (
    <Page title={t('sr.depTitle')} sub={t('sr.source')} actions={<Reveal show={show} onToggle={() => setShow(!show)} />}>
      {q.isLoading && <Loading />}
      {q.error && <ErrorBox error={q.error} onRetry={() => q.refetch()} />}
      {q.data && (q.data.elements.length === 0 ? <Card><Empty title={t('sr.depEmpty')} /></Card> : (
        <Card flush>
          <div className="scroll">
            <table className="tbl">
              <thead><tr><th>{t('col.mission')}</th><th>{t('col.date')}</th><th>{t('col.route')}</th><th className="num">{t('col.amount')}</th><th>{t('col.status')}</th></tr></thead>
              <tbody>{q.data.elements.map((d) => (
                <tr key={d.id}>
                  <td><b>{d.objet ?? '—'}</b>{d.numeroOrdreMission && <small className="muted mono" style={{ display: 'block' }}>{d.numeroOrdreMission}</small>}</td>
                  <td>{day(d.dateDepart)} → {day(d.dateRetour)}</td>
                  <td>{lib(d.depart)} → {lib(d.arrivee)}</td>
                  <td className="num">{d.montantTotal != null ? money(Number(d.montantTotal)) : '—'}</td>
                  <td><Pill status={tone(d.statut?.code)} label={lib(d.statut)} /></td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        </Card>
      ))}
    </Page>
  );
}
