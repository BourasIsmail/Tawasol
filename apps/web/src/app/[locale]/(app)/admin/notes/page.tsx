'use client';

import { useState } from 'react';
import { useTranslations } from 'next-intl';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { Card, Empty, ErrorBox, Field, Loading, Page, Row, WebOnly } from '@/components/ui';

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
  const del = useMutation({ mutationFn: (id: string) => api(`admin/notes/${id}`, { method: 'DELETE' }), onSuccess: () => qc.invalidateQueries({ queryKey: ['admin-notes'] }) });
  return (
    <WebOnly>
      <Page title={t('an.title')} sub={t('an.intro')}>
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
