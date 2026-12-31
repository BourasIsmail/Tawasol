'use client';

import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { Card, Empty, ErrorBox, Field, Loading, Page, Row, WebOnly } from '@/components/ui';

interface Anomalie { ligne: number; message: string; niveau: string }
interface Controle { annee: number; remplacees: number; rapport: { total: number; valides: number; avertissements: number; erreurs: number; anomalies: Anomalie[] } }
interface Note { id: string; annee: number; note: number; appreciation?: string; matricule: string; nomFr: string; prenomFr: string }

/** Notes annuelles : saisie directe par l'administrateur, publiée à l'agent concerné. */
export default function NotesAdmin() {
  const t = useTranslations();
  const qc = useQueryClient();
  const [annee, setAnnee] = useState(String(new Date().getFullYear() - 1));
  const [f, setF] = useState({ matricule: '', note: '', appreciation: '' });
  const list = useQuery({ queryKey: ['admin-notes', annee], queryFn: () => api<Note[]>(`admin/notes?annee=${encodeURIComponent(annee)}`) });
  const save = useMutation({
    mutationFn: () => api('admin/notes', { method: 'PUT', json: { matricule: f.matricule.trim(), annee: Number(annee), note: Number(f.note.replace(',', '.')), appreciation: f.appreciation || undefined } }),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-notes'] }); setF({ matricule: '', note: '', appreciation: '' }); },
  });
  const [file, setFile] = useState<File | null>(null);
  const [ctl, setCtl] = useState<Controle | null>(null);
  const [done, setDone] = useState(false);
  const form = () => { const fd = new FormData(); fd.append('fichier', file!); return fd; };
  const check = useMutation({ mutationFn: () => api<Controle>('admin/notes/import/controle', { method: 'POST', body: form() }), onSuccess: (c) => { setCtl(c); setDone(false); } });
  const run = useMutation({ mutationFn: () => api<Controle>('admin/notes/import', { method: 'POST', body: form() }), onSuccess: (c) => { setCtl(c); setDone(true); setAnnee(String(c.annee)); qc.invalidateQueries({ queryKey: ['admin-notes'] }); } });
  const del = useMutation({ mutationFn: (id: string) => api(`admin/notes/${id}`, { method: 'DELETE' }), onSuccess: () => qc.invalidateQueries({ queryKey: ['admin-notes'] }) });
  return (
    <WebOnly>
      <Page title={t('an.title')} sub={t('an.intro')}>
        <Card title={t('an.importTitle')}>
          <p className="muted" style={{ margin: '0 0 8px' }}>{t('an.importHint')}</p>
          <div className="drop"><Field label={t('rhimp.file')}><input type="file" accept=".xlsx" onChange={(e) => { setFile(e.target.files?.[0] ?? null); setCtl(null); setDone(false); }} /></Field></div>
          {(check.error ?? run.error) != null && <ErrorBox error={check.error ?? run.error} />}
          {ctl && (
            <>
              <div className="g4"><div className="stat"><span>{t('an.year')}</span><b>{ctl.annee}</b></div><div className="stat"><span>{t('rhimp.valid')}</span><b>{ctl.rapport.valides}</b></div><div className="stat"><span>{t('rhimp.warnings')}</span><b>{ctl.rapport.avertissements}</b></div><div className="stat"><span>{t('rhimp.errors')}</span><b>{ctl.rapport.erreurs}</b></div></div>
              {ctl.rapport.anomalies.slice(0, 50).map((a, i) => <div className="rw" key={i}><div className="rm"><b>{a.ligne ? `${t('rhimp.line')} ${a.ligne}` : '—'}</b><small>{a.message}</small></div></div>)}
              {done && <p className="okt" role="status">{t('an.imported', { n: ctl.rapport.valides })}</p>}
            </>
          )}
          <div className="acts">
            <button type="button" className="btn" disabled={!file || check.isPending} onClick={() => check.mutate()}>{t('rhimp.check')}</button>
            <button type="button" className="btn pri" disabled={!ctl || done || ctl.rapport.valides === 0 || run.isPending} onClick={() => run.mutate()}>{t('rhimp.importNow', { n: ctl?.rapport.valides ?? 0 })}</button>
          </div>
        </Card>
        <Card>
          <div className="ff c2">
            <Field label={t('an.matricule')}><input value={f.matricule} onChange={(e) => setF({ ...f, matricule: e.target.value })} /></Field>
            <Field label={t('an.year')}><input type="number" value={annee} onChange={(e) => setAnnee(e.target.value)} /></Field>
            <Field label={t('an.note')}><input inputMode="decimal" value={f.note} onChange={(e) => setF({ ...f, note: e.target.value })} /></Field>
            <Field label={t('an.appreciation')}><input value={f.appreciation} onChange={(e) => setF({ ...f, appreciation: e.target.value })} /></Field>
          </div>
          {save.error != null && <ErrorBox error={save.error} />}
          {save.isSuccess && <p className="okt" role="status">{t('an.saved')}</p>}
          <div className="acts"><button type="button" className="btn pri" disabled={!f.matricule.trim() || !f.note.trim() || save.isPending} onClick={() => save.mutate()}>{t('an.save')}</button></div>
        </Card>
        {list.isLoading && <Loading />}
        {list.error && <ErrorBox error={list.error} onRetry={() => list.refetch()} />}
        {list.data && (list.data.length === 0 ? <Card><Empty title={t('an.empty')} /></Card> : (
          <Card flush>
            {list.data.map((n) => (
              <Row key={n.id} main={`${n.nomFr} ${n.prenomFr}`} sub={<span className="mono">{n.matricule}{n.appreciation ? ` · ${n.appreciation}` : ''}</span>}
                right={<><b className="mono">{String(n.note).replace('.', ',')}/20</b><button type="button" className="btn sm" onClick={() => window.confirm(t('an.confirmDelete')) && del.mutate(n.id)}>{t('an.delete')}</button></>} />
            ))}
          </Card>
        ))}
      </Page>
    </WebOnly>
  );
}
