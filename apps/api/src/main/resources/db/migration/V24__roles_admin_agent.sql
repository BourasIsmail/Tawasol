-- V24 : deux rôles seulement, « agent » et « admin ».
-- Les comptes rh et responsable deviennent agent (leurs données ne sont pas touchées), les rôles inutiles sont supprimés.

SET @agent_id := (SELECT id FROM role WHERE code = 'agent_standard');
SET @admin_id := (SELECT id FROM role WHERE code = 'admin_technique');

UPDATE utilisateur SET role_id = @agent_id, role = 'agent' WHERE role IN ('rh', 'responsable');
UPDATE utilisateur SET role_id = @agent_id WHERE role = 'agent' AND (role_id IS NULL OR role_id <> @agent_id);
UPDATE utilisateur SET role_id = @admin_id WHERE role = 'admin' AND (role_id IS NULL OR role_id <> @admin_id);

-- P4071 (compte AD) devient administrateur ; le compte local « admin » reste le compte de secours.
UPDATE utilisateur u JOIN personnel p ON p.id = u.personnel_id
   SET u.role = 'admin', u.role_id = @admin_id
 WHERE p.matricule = 'P4071';

DELETE FROM role WHERE code NOT IN ('agent_standard', 'admin_technique');

ALTER TABLE role MODIFY profil enum('agent','admin') COLLATE utf8mb4_unicode_ci NOT NULL;
ALTER TABLE utilisateur MODIFY role enum('agent','admin') COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'agent';
