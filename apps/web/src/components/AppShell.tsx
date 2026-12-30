'use client';

import { useEffect, type ReactNode } from 'react';
import { useLocale, useTranslations } from 'next-intl';
import { usePathname, useRouter } from 'next/navigation';
import Link from 'next/link';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/client';
import { Icon } from './Icon';
import { Loading } from './ui';

/** Entrées de navigation de la maquette, par profil : même ordre, mêmes icônes, mêmes libellés. m = présent dans la barre basse du téléphone. */
export interface Item { id: string; icon: string; href: string; m?: boolean; sep?: boolean }

const AGENT: Item[] = [
  { id: 'dashboard', icon: 'home', href: '/dashboard', m: true },
  { id: 'fiche', icon: 'user', href: '/fiche' },
  { id: 'conges', icon: 'cal', href: '/conges', m: true },
  { id: 'deplacements', icon: 'plane', href: '/deplacements', m: true },
  { id: 'paie', icon: 'wallet', href: '/paie', m: true },
  { id: 'note', icon: 'star', href: '/note' },
  { id: 'documents', icon: 'book', href: '/documents' },
  { id: 'notifications', icon: 'bell', href: '/notifications' },
];

const ADMIN: Item[] = [
  { id: 'accounts', icon: 'users', href: '/admin/comptes', m: true },
  { id: 'imports', icon: 'up', href: '/admin/imports', m: true },
  { id: 'lots', icon: 'list', href: '/admin/lots' },
  { id: 'adminNotes', icon: 'star', href: '/admin/notes', m: true },
  { id: 'hrPub', icon: 'book', href: '/admin/publications', m: true },
  { id: 'purge', icon: 'shield', href: '/admin/purge' },
  { id: 'audit', icon: 'shield', href: '/admin/audit' },
];

interface Me { userId: string; role: string; personnel?: { prenomFr: string; nomFr: string; prenomAr: string; nomAr: string } }

export function useMe() {
  return useQuery({ queryKey: ['me'], queryFn: () => api<Me>('me') });
}

/** Liste de navigation : l'espace admin sous /admin, l'espace agent partout ailleurs (un admin lié à un agent a les deux). */
export function useNav(): { items: Item[]; space: 'agent' | 'admin' } {
  const locale = useLocale();
  const path = usePathname().replace(new RegExp(`^/${locale}`), '') || '/';
  const me = useMe();
  const space: 'agent' | 'admin' = me.data?.role === 'admin' && path.startsWith('/admin') ? 'admin' : 'agent';
  const base = space === 'admin' ? ADMIN : AGENT;
  const items = space === 'admin' && me.data?.personnel ? [...base, { id: 'mySpace', icon: 'user', href: '/dashboard', sep: true }] : base;
  return { items, space };
}

export function AppShell({ children }: { children: ReactNode }) {
  const t = useTranslations();
  const locale = useLocale();
  const pathFull = usePathname();
  const path = pathFull.replace(new RegExp(`^/${locale}`), '') || '/';
  const router = useRouter();
  const me = useMe();
  const { items, space } = useNav();
  const unread = useQuery({ queryKey: ['notif-count'], queryFn: () => api<{ nonLues: number }>('notifications?limit=1'), refetchInterval: 60_000, enabled: !!me.data?.personnel });
  const isAdmin = me.data?.role === 'admin';

  useEffect(() => { if (isAdmin && !me.data?.personnel && !path.startsWith('/admin')) router.replace(`/${locale}/admin/comptes`); }, [isAdmin, me.data?.personnel, path, locale, router]);

  async function logout() {
    await fetch('/web/auth/logout', { method: 'POST' });
    window.location.href = `/${locale}/login`;
  }

  const name = me.data?.personnel ? (locale === 'ar' ? `${me.data.personnel.prenomAr} ${me.data.personnel.nomAr}` : `${me.data.personnel.prenomFr} ${me.data.personnel.nomFr}`) : isAdmin ? t('nv.role_admin') : '';
  const initials = name.split(' ').map((p) => p[0]).slice(0, 2).join('');
  const count = unread.data?.nonLues ?? 0;

  /** Actif : même chemin ; pour les entrées qui partagent un chemin (filtres de statut), le paramètre statut départage. */
  const isOn = (it: Item): boolean => path === it.href || path.startsWith(`${it.href}/`);

  const label = (it: Item) => t(`nv.${it.id}`);
  const mobile = items.filter((i) => i.m).slice(0, 4);
  const chip = space === 'admin' ? t('nv.role_admin') : t('nv.role_agent');
  const rib = space === 'admin' ? 'rib_ad' : 'rib_ag';
  const blocked = me.data && path.startsWith('/admin') && !isAdmin;
  const canShow = !!me.data?.personnel || (isAdmin && path.startsWith('/admin'));
  // un admin lié à un agent garde un moyen de revenir à l'espace d'administration
  const back = space === 'agent' && isAdmin && path !== '/plus' ? { href: '/admin/comptes', text: t('nv.backToAdmin') } : null;

  return (
    <div className="app">
      <aside className="side">
        <div className="logo">
          <svg width="26" height="26" viewBox="0 0 38 38" aria-hidden="true"><circle cx="15" cy="19" r="11" fill="#fff" opacity=".9" /><circle cx="24" cy="19" r="11" fill="none" stroke="#fff" strokeWidth="3" /></svg>
          <span>{t('app.name')}</span>
        </div>
        <nav aria-label="Navigation" style={{ display: 'contents' }}>
          {items.map((it) => (
            <span key={it.id} style={{ display: 'contents' }}>
              {it.sep && <hr />}
              <Link href={`/${locale}${it.href}`} className={isOn(it) ? 'on' : ''} aria-current={isOn(it) ? 'page' : undefined}>
                <Icon name={it.icon} /><span>{label(it)}</span>{it.id === 'notifications' && count > 0 && <b className="badge">{count}</b>}
              </Link>
            </span>
          ))}
          {back && <Link href={`/${locale}${back.href}`}><Icon name="chev" className="chev" /><span>{back.text}</span></Link>}
        </nav>
        <button type="button" className="logout" onClick={logout}>{t('nav.logout')}</button>
      </aside>
      <div className="col">
        <div className="tb">
          <div className="s"><Icon name="search" /><span>{t('nv.search')}</span></div>
          <span className="grow" />
          <div className="u">
            <span className="pill">{chip}</span>
            <Link href={`/${locale}/notifications`} className="bell" aria-label={t('nav.notifications')}><Icon name="bell" />{count > 0 && <b className="badge">{count}</b>}</Link>
            <div className="av" aria-hidden="true">{initials}</div>
            <b className="uname">{name}</b>
            <Link className="lang" href={`/${locale === 'fr' ? 'ar' : 'fr'}${path}`} hrefLang={locale === 'fr' ? 'ar' : 'fr'}>{locale === 'fr' ? 'العربية' : 'Français'}</Link>
          </div>
        </div>
        <main className="main">
          <div className="rib"><Icon name="lock" />{t(`nv.${rib}`)}</div>
          {me.isLoading && <Loading />}
          {me.data && !me.data.personnel && !isAdmin && <p className="ban">{t('nav.noAgent')}</p>}
          {blocked && <p className="ban bad" role="alert">{t('errors.ACCESS_DENIED')}</p>}
          {canShow && !blocked && children}
        </main>
      </div>
      <nav className="bt" aria-label="Navigation">
        {mobile.map((it) => (
          <Link key={it.id} href={`/${locale}${it.href}`} className={isOn(it) ? 'on' : ''}><Icon name={it.icon} /><span>{label(it)}</span>{it.id === 'notifications' && count > 0 && <b className="badge">{count}</b>}</Link>
        ))}
        <Link href={`/${locale}/plus`} className={path === '/plus' ? 'on' : ''}><Icon name="menu" /><span>{t('nv.more')}</span></Link>
      </nav>
    </div>
  );
}
