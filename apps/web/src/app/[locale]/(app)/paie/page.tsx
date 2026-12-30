'use client';

import { useState } from 'react';
import { useLocale, useTranslations } from 'next-intl';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { fmtMoney, fmtMonth } from '@/lib/format';
import { Icon } from '@/components/Icon';
import { Card, Empty, ErrorBox, Loading, MASK, Page, Reveal } from '@/components/ui';

type Tab = 'payslips' | 'credits';
const PATH: Record<Tab, string> = { payslips: 'me/bulletins', credits: 'me/credits' };
type Any = Record<string, never> & Record<string, string | number>;

export default function Paie() {
  const t = useTranslations();
  const locale = useLocale();
  const [tab, setTab] = useState<Tab>('payslips');
  const [show, setShow] = useState(false);
  const q = useQuery({ queryKey: ['paie', tab], queryFn: () => api<Any[]>(PATH[tab]) });
  const money = (n: unknown) => (show ? `${fmtMoney(locale, Number(n))} ${t('common.mad')}` : `${MASK} ${t('common.mad')}`);
  const month = (r: Any) => { const m = fmtMonth(locale, Number(r.annee), Number(r.mois)); return m.charAt(0).toUpperCase() + m.slice(1); };
  return (
    <Page title={t('pay.title')} sub={t('pay.private')} actions={<Reveal show={show} onToggle={() => setShow(!show)} />}>
      <div className="tabs" role="tablist">
        {(['payslips', 'credits'] as Tab[]).map((k) => <button key={k} type="button" role="tab" aria-pressed={tab === k} onClick={() => setTab(k)}>{t(`pay.${k}`)}</button>)}
      </div>
      {q.isLoading && <Loading />}
      {q.error && <ErrorBox error={q.error} onRetry={() => q.refetch()} />}
      {q.data && (q.data.length === 0 ? <Card><Empty title={t('pay.empty')} /></Card> : (
        <Card flush>
          <div className="scroll">
            {tab === 'payslips' ? (
              <table className="tbl">
                <thead><tr><th>{t('col.month')}</th><th className="num">{t('col.family')}</th><th className="num">{t('col.mutual')}</th><th className="num">{t('col.net')}</th><th /></tr></thead>
                <tbody>{q.data.map((r) => (
                  <tr key={r.id}>
                    <td><b>{month(r)}</b></td>
                    <td className="num">{money(r.allocFamiliale)}</td>
                    <td className="num">{money(r.retenueMutuelle)}</td>
                    <td className="num"><b>{money(r.salaireNet)}</b></td>
                    <td className="num"><a className="btn sm" href={`/web/bff/me/bulletins/${r.id}/pdf`} target="_blank" rel="noopener"><Icon name="down" />{t('pay.pdf')}</a></td>
                  </tr>
                ))}</tbody>
              </table>
            ) : (
              <table className="tbl">
                <thead><tr><th>{t('col.bank')}</th><th className="num">{t('col.monthly')}</th><th className="num">{t('col.monthsLeft')}</th><th className="num">{t('col.remaining')}</th></tr></thead>
                <tbody>{q.data.map((r) => (
                  <tr key={r.id}>
                    <td><b>{String(r.banque)}</b></td>
                    <td className="num">{money(r.mensualite)}</td>
                    <td className="num">{r.nbMoisRestants}</td>
                    <td className="num"><b>{money(r.montantRestant)}</b></td>
                  </tr>
                ))}</tbody>
              </table>
            )}
          </div>
        </Card>
      ))}
      <small className="muted">{t('pay.disclaimer')}</small>
    </Page>
  );
}
