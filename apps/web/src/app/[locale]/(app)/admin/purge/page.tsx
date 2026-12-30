'use client';

import { useTranslations } from 'next-intl';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { Card, Empty, ErrorBox, Page, Row, WebOnly } from '@/components/ui';

interface Ligne { id: string; login: string; agent?: string; role: string; raison?: string }
interface Simulation { comptesTotal: number; comptesAnnuaire: number; aSupprimer: Ligne[]; proteges: Ligne[]; jeton: string }

/** Suppression des comptes absents de l'annuaire AD : simulation d'abord, puis confirmation de CETTE liste seulement. */
export default function Purge() {
  const t = useTranslations();
  const qc = useQueryClient();
  const sim = useMutation({ mutationFn: () => api<Simulation>('admin/ldap/purge/simulation') });
  const run = useMutation({
    mutationFn: (jeton: string) => api<{ supprimes: number }>('admin/ldap/purge', { method: 'POST', json: { jeton } }),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-comptes'] }); },
  });
  const s = sim.data;
  const confirmer = () => { if (s && window.confirm(t('pg.confirmAsk'))) run.mutate(s.jeton); };
  return (
    <WebOnly>
      <Page title={t('pg.title')} sub={t('pg.intro')}>
        <div className="acts"><button type="button" className="btn pri" disabled={sim.isPending} onClick={() => { run.reset(); sim.mutate(); }}>{t('pg.simulate')}</button></div>
        {sim.error != null && <ErrorBox error={sim.error} />}
        {run.error != null && <ErrorBox error={run.error} />}
        {run.isSuccess && <div className="ban ok" role="status"><div><b>{t('pg.done', { n: run.data.supprimes })}</b></div></div>}
        {s && !run.isSuccess && (
          <>
            <p className="muted">{t('pg.total', { n: s.comptesTotal })} · {t('pg.ad', { n: s.comptesAnnuaire })} · {t('pg.toDelete', { n: s.aSupprimer.length })}</p>
            {s.aSupprimer.length === 0 ? <Card><Empty title={t('pg.none')} /></Card> : (
              <>
                <Card flush>{s.aSupprimer.map((c) => <Row key={c.id} main={<span className="mono">{c.login}</span>} sub={c.agent ?? ''} right={<span className="pill n">{c.role}</span>} />)}</Card>
                <div className="acts"><button type="button" className="btn bad" disabled={run.isPending} onClick={confirmer}>{t('pg.confirm', { n: s.aSupprimer.length })}</button></div>
              </>
            )}
            {s.proteges.length > 0 && (
              <Card title={t('pg.protected')} flush>{s.proteges.map((c) => <Row key={c.id} main={<span className="mono">{c.login}</span>} sub={c.raison ?? ''} />)}</Card>
            )}
          </>
        )}
      </Page>
    </WebOnly>
  );
}
