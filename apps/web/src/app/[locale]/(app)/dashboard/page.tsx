'use client';

import { useLocale, useTranslations } from 'next-intl';
import Link from 'next/link';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { cap, fmtDate, fmtLongDate, fmtMonthShort } from '@/lib/format';
import { Card, Empty, ErrorBox, Loading, Page, Pill, Row } from '@/components/ui';
import { Icon } from '@/components/Icon';
import { useMe } from '@/components/AppShell';

interface Dash { dernierBulletin?: { annee: number; mois: number }; derniereNote?: { annee: number; note: number }; ficheConfirmeeLe?: string | null }
interface Annonce { id: string; titre: string; publieLe: string }
interface Lib { code: string; fr?: string; ar?: string }
interface Conge { id: number; type: Lib | null; statut: Lib | null; dateDebut?: string; dateFin?: string; nombreJours?: number }
interface Dep { id: number; objet?: string; dateDepart?: string; dateRetour?: string | null; statut: Lib | null; arrivee: Lib | null }
interface Doc { id: string }
interface Solde { annee: number; droit: number | null; reporte: number; pris: number; restant: number | null }

export default function Dashboard() {
  const t = useTranslations();
  const locale = useLocale();
  const me = useMe();
  const dash = useQuery({ queryKey: ['dash'], queryFn: () => api<Dash>('me/tableau-de-bord') });
  const ann = useQuery({ queryKey: ['annonces'], queryFn: () => api<Annonce[]>('annonces') });
  const docs = useQuery({ queryKey: ['documents'], queryFn: () => api<Doc[]>('documents'), retry: false });
  // congés et déplacements lus en direct dans Suivi RH : son indisponibilité ne bloque pas le tableau de bord
  const cg = useQuery({ queryKey: ['mes-conges'], queryFn: () => api<{ elements: Conge[] }>('me/conges'), retry: false });
  const dp = useQuery({ queryKey: ['mes-deplacements'], queryFn: () => api<{ elements: Dep[] }>('me/deplacements'), retry: false });
  const sd = useQuery({ queryKey: ['solde-conges'], queryFn: () => api<Solde>('me/conges/solde'), retry: false });
  const p = me.data?.personnel;
  const ar = locale === 'ar';
  const name = p ? cap(ar ? p.prenomAr : p.prenomFr) : '';
  if (dash.isLoading) return <Loading />;
  if (dash.error) return <ErrorBox error={dash.error} onRetry={() => dash.refetch()} />;
  const d = dash.data!;
  const annee = new Date().getFullYear();
  const lib = (l: Lib | null | undefined) => (l ? (ar ? l.ar : l.fr) ?? l.code : '');
  const day = (s?: string | null) => (s ? fmtDate(locale, s.slice(0, 10)) : '—');
  const toneC = (c?: string) => (c === 'finalized' ? 'approuvee' : c === 'cancelled' ? 'annulee' : 'soumise');
  const toneD = (c?: string) => (c === 'paid' ? 'payee' : c === 'finalized' ? 'approuvee' : c === 'cancelled' ? 'annulee' : 'soumise');
  const pris = cg.data?.elements.filter((c) => c.statut?.code === 'finalized' && c.dateDebut?.startsWith(String(annee))).length;
  const empty = (txt: string) => <div className="empty" style={{ padding: 18 }}><b>{txt}</b></div>;
  return (
    <Page title={t('dash.hello', { name })} sub={fmtLongDate(locale)}>
      {!d.ficheConfirmeeLe && (
        <div className="ban warn"><Icon name="alert" /><div><b>{t('dash.verifyTitle')}</b><small>{t('dash.verifyText')}</small></div><Link className="btn pri" href={`/${locale}/fiche`}>{t('dash.verify')}</Link></div>
      )}
      <div className="g4">
        <div className="stat"><span>{t('sr.congesYear', { year: annee })}</span><b>{pris ?? '—'}</b></div>
        <div className="stat"><span>{t('sr.restant', { year: annee })}</span><b>{sd.data?.restant != null ? sd.data.restant : '—'}</b><small>{sd.data?.restant != null ? t('sr.restantDetail', { droit: sd.data.droit ?? 0, report: sd.data.reporte, pris: sd.data.pris }) : t('sr.restantUnknown')}</small></div>
        <div className="stat"><span>{t('dash.lastPayslip')}</span><b>{d.dernierBulletin ? fmtMonthShort(locale, d.dernierBulletin.annee, d.dernierBulletin.mois) : '—'}</b></div>
        <div className="stat"><span>{d.derniereNote ? t('dash.noteYear', { year: d.derniereNote.annee }) : t('dash.lastNote')}</span><b>{d.derniereNote ? `${String(d.derniereNote.note).replace('.', ',')}/20` : '—'}</b></div>
      </div>
      <div className="dash">
        <div className="l">
          <Card title={t('dos.recentLeaves')} action={<Link className="linkbtn" href={`/${locale}/conges`}>{t('dos.all')}</Link>} flush>
            {cg.data?.elements.length ? (
              <table className="tbl">
                <thead><tr><th>{t('col.type')}</th><th>{t('col.period')}</th><th className="num">{t('col.duration')}</th><th>{t('col.status')}</th></tr></thead>
                <tbody>{cg.data.elements.slice(0, 4).map((c) => (
                  <tr key={c.id}><td><b>{lib(c.type)}</b></td><td>{day(c.dateDebut)} → {day(c.dateFin)}</td><td className="num">{c.nombreJours != null ? t('common.days', { n: c.nombreJours }) : '—'}</td><td><Pill status={toneC(c.statut?.code)} label={lib(c.statut)} /></td></tr>
                ))}</tbody>
              </table>
            ) : empty(t('sr.congesEmpty'))}
          </Card>
          <Card title={t('dos.recentTrips')} action={<Link className="linkbtn" href={`/${locale}/deplacements`}>{t('dos.all')}</Link>} flush>
            {dp.data?.elements.length ? (
              <table className="tbl">
                <thead><tr><th>{t('col.mission')}</th><th>{t('col.date')}</th><th>{t('col.status')}</th></tr></thead>
                <tbody>{dp.data.elements.slice(0, 4).map((x) => (
                  <tr key={x.id}><td><b>{x.objet ?? '—'}</b><small className="muted" style={{ display: 'block' }}>{lib(x.arrivee)}</small></td><td>{day(x.dateDepart)} → {day(x.dateRetour)}</td><td><Pill status={toneD(x.statut?.code)} label={lib(x.statut)} /></td></tr>
                ))}</tbody>
              </table>
            ) : empty(t('sr.depEmpty'))}
          </Card>
        </div>
        <div className="r">
          <Card title={t('dos.title')} flush>
            <dl className="kvl">
              <div><dt>{t('dos.matricule')}</dt><dd className="mono">{p?.matricule ?? '—'}</dd></div>
              <div><dt>{t('dos.grade')}</dt><dd>{(ar ? p?.gradeAr : p?.gradeFr) ?? '—'}{p?.echelle != null ? ` · ${p.echelle}` : ''}</dd></div>
              <div><dt>{t('dos.service')}</dt><dd>{(ar ? p?.structureAr : p?.structureFr) ?? '—'}</dd></div>
              <div><dt>{t('dos.status')}</dt><dd><span className={`pill ${p?.actif === false ? '' : 'ok'}`}>{p?.actif === false ? t('dos.inactive') : t('dos.active')}</span></dd></div>
            </dl>
          </Card>
          <Card title={t('dash.announcements')} flush>
            {ann.data?.length ? ann.data.slice(0, 3).map((a) => <Row key={a.id} main={a.titre} sub={fmtDate(locale, a.publieLe)} />) : empty(t('docs.empty'))}
          </Card>
          <Card title={t('dos.docsTitle')} flush>
            {docs.data?.length ? <Row main={t('dos.docsTitle')} sub={String(docs.data.length)} right={<Link className="linkbtn" href={`/${locale}/documents`}>{t('dos.docsAll')}</Link>} /> : (
              <div className="empty" style={{ padding: 18 }}><b>{t('dos.docsEmpty')}</b><Link className="linkbtn" href={`/${locale}/documents`}>{t('dos.docsAll')}</Link></div>
            )}
          </Card>
          <Card title={t('dos.journal')} flush>
            <ul className="jr">
              <li>{d.ficheConfirmeeLe ? <>{t('dos.fiche', { date: fmtDate(locale, d.ficheConfirmeeLe) })}</> : t('dos.ficheTodo')}</li>
              {d.dernierBulletin && <li>{t('dash.lastPayslip')} · {fmtMonthShort(locale, d.dernierBulletin.annee, d.dernierBulletin.mois)}</li>}
            </ul>
          </Card>
        </div>
      </div>
    </Page>
  );
}
