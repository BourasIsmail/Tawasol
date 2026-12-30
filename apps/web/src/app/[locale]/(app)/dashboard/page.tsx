'use client';

import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { cap, fmtDate, fmtLongDate, fmtMonthShort } from '@/lib/format';
import { Card, Empty, ErrorBox, Loading, Page, Row } from '@/components/ui';
import { Icon } from '@/components/Icon';
import { useMe } from '@/components/AppShell';

interface Dash { dernierBulletin?: { annee: number; mois: number }; derniereNote?: { annee: number; note: number }; ficheConfirmeeLe?: string | null }
interface Annonce { id: string; titre: string; publieLe: string }
interface Conge { statut: { code: string } | null; dateDebut?: string; dateFin?: string }

export default function Dashboard() {
  const t = useTranslations();
  const locale = useLocale();
  const me = useMe();
  const dash = useQuery({ queryKey: ['dash'], queryFn: () => api<Dash>('me/tableau-de-bord') });
  const ann = useQuery({ queryKey: ['annonces'], queryFn: () => api<Annonce[]>('annonces') });
  // congés lus en direct dans Suivi RH : une indisponibilité de Suivi RH ne bloque pas le tableau de bord
  const cg = useQuery({ queryKey: ['mes-conges'], queryFn: () => api<{ elements: Conge[] }>('me/conges'), retry: false });
  const p = me.data?.personnel;
  const name = p ? cap(locale === 'ar' ? p.prenomAr : p.prenomFr) : '';
  if (dash.isLoading) return <Loading />;
  if (dash.error) return <ErrorBox error={dash.error} onRetry={() => dash.refetch()} />;
  const d = dash.data!;
  const annee = new Date().getFullYear();
  const enCours = cg.data?.elements.filter((c) => c.statut?.code === 'finalized' && c.dateDebut && c.dateDebut.startsWith(String(annee))).length;
  return (
    <Page title={t('dash.hello', { name })} sub={fmtLongDate(locale)}>
      {!d.ficheConfirmeeLe && (
        <div className="ban warn"><Icon name="alert" /><div><b>{t('dash.verifyTitle')}</b><small>{t('dash.verifyText')}</small></div><Link className="btn pri" href={`/${locale}/fiche`}>{t('dash.verify')}</Link></div>
      )}
      <div className="g4">
        <div className="stat"><span>{t('sr.congesYear', { year: annee })}</span><b>{enCours ?? '—'}</b></div>
        <div className="stat"><span>{t('dash.lastPayslip')}</span><b>{d.dernierBulletin ? fmtMonthShort(locale, d.dernierBulletin.annee, d.dernierBulletin.mois) : '—'}</b></div>
        <div className="stat"><span>{d.derniereNote ? t('dash.noteYear', { year: d.derniereNote.annee }) : t('dash.lastNote')}</span><b>{d.derniereNote ? `${String(d.derniereNote.note).replace('.', ',')}/20` : '—'}</b></div>
      </div>
      <div className="acts">
        <Link className="btn pri" href={`/${locale}/conges`}><Icon name="cal" />{t('nv.conges')}</Link>
        <Link className="btn" href={`/${locale}/deplacements`}><Icon name="plane" />{t('nv.deplacements')}</Link>
        <Link className="btn" href={`/${locale}/paie`}><Icon name="wallet" />{t('dash.seeAll')}</Link>
      </div>
      <Card title={t('dash.announcements')} flush>
        {ann.data?.length ? ann.data.slice(0, 4).map((a) => <Row key={a.id} main={a.titre} sub={fmtDate(locale, a.publieLe)} />) : <Empty title={t('docs.empty')} />}
      </Card>
    </Page>
  );
}
