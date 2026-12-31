-- Profil de l'import : « rh » = fichier mensuel au format natif de la RH (lecture directe, sans correspondance de colonnes).
-- Un lot « rh » de crédits est un instantané complet : à sa publication, les crédits publiés qui n'y figurent plus sont remplacés.
ALTER TABLE import_lot ADD COLUMN profil VARCHAR(20) NULL;
