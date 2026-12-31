-- Numéro de somme (SOM) : identifiant de paie, renseigné par l'import du fichier Personnel de la RH et utilisé pour contrôler les autres imports.
ALTER TABLE personnel ADD COLUMN som VARCHAR(15) NULL, ADD KEY idx_personnel_som (som);
