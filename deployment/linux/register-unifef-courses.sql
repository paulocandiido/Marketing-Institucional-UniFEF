-- Owner-authorized catalog only. No Instagram profiles, grants, users or publication changes.
-- Run with psql -X -qAt -v ON_ERROR_STOP=1 -v actor_username=paulo.candido.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '30s';
SET LOCAL search_path = pg_catalog, public, pg_temp;
SELECT set_config('unifef.catalog_actor', :'actor_username', true) AS catalog_actor \gset

-- Hold the actor until commit: access revocation cannot race this authorized import.
CREATE TEMP TABLE catalog_actor ON COMMIT DROP AS
SELECT id FROM public.app_users
WHERE username = current_setting('unifef.catalog_actor')
  AND username = 'paulo.candido' AND role = 'MANAGEMENT'
  AND active AND NOT activation_pending
FOR SHARE;
DO $$ BEGIN
  IF (SELECT count(*) FROM catalog_actor) <> 1 THEN
    RAISE EXCEPTION 'Catalog import requires the active, activated personal management account';
  END IF;
END $$;

-- Serialize against ordinary INSERT/UPDATE as well as another invocation of this import.
LOCK TABLE public.courses IN SHARE ROW EXCLUSIVE MODE;
CREATE FUNCTION pg_temp.catalog_course_key(value text) RETURNS text
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
  SELECT lower(btrim(regexp_replace(
    regexp_replace(normalize(value, NFD), U&'[\0300-\036f]', '', 'g'),
    '[[:space:]]+', ' ', 'g')))
$$;

CREATE TEMP TABLE catalog_requested (ordinal integer PRIMARY KEY, name text NOT NULL) ON COMMIT DROP;
INSERT INTO catalog_requested VALUES
  (1, 'Administração'),
  (2, 'Agronomia'),
  (3, 'Arquitetura e Urbanismo'),
  (4, 'Biomedicina'),
  (5, 'Ciências Biológicas'),
  (6, 'Ciências Contábeis'),
  (7, 'Direito'),
  (8, 'Educação Física'),
  (9, 'Enfermagem'),
  (10, 'Engenharia Ambiental e Sanitária'),
  (11, 'Engenharia Civil'),
  (12, 'Engenharia de Produção'),
  (13, 'Estética e Cosmética'),
  (14, 'Farmácia'),
  (15, 'Fisioterapia'),
  (16, 'Fonoaudiologia'),
  (17, 'Geografia'),
  (18, 'História'),
  (19, 'Jornalismo'),
  (20, 'Letras - Português e Inglês'),
  (21, 'Matemática'),
  (22, 'Medicina Veterinária'),
  (23, 'Nutrição'),
  (24, 'Pedagogia'),
  (25, 'Psicologia'),
  (26, 'Publicidade e Propaganda'),
  (27, 'Química'),
  (28, 'Serviço Social'),
  (29, 'Sistemas de Informação'),
  (30, 'Tecnologia em Agrimensura'),
  (31, 'Tecnologia em Produção Sucroalcooleira'),
  (32, 'Terapia Ocupacional');

CREATE TEMP TABLE catalog_existing ON COMMIT DROP AS
SELECT r.ordinal, bool_or(NOT c.active) AS has_inactive
FROM catalog_requested r JOIN public.courses c
  ON pg_temp.catalog_course_key(c.name) = pg_temp.catalog_course_key(r.name)
GROUP BY r.ordinal;

CREATE TEMP TABLE catalog_created ON COMMIT DROP AS
WITH added AS (
  INSERT INTO public.courses (id, name, active, created_at, version)
  SELECT gen_random_uuid(), r.name, true, current_timestamp, 0
  FROM catalog_requested r
  WHERE NOT EXISTS (SELECT 1 FROM catalog_existing e WHERE e.ordinal = r.ordinal)
  ORDER BY r.ordinal
  RETURNING id, name
) SELECT id, name FROM added;

INSERT INTO public.audit_logs (id, actor_id, action, resource_type, resource_id, details, created_at)
SELECT gen_random_uuid(), a.id, 'COURSE_CREATED', 'COURSE', c.id, c.name, current_timestamp
FROM catalog_created c CROSS JOIN catalog_actor a;

DO $$ BEGIN
  IF (SELECT count(*) FROM catalog_requested) <> 32
     OR (SELECT count(DISTINCT pg_temp.catalog_course_key(name)) FROM catalog_requested) <> 32
     OR EXISTS (SELECT 1 FROM catalog_requested r WHERE NOT EXISTS (
       SELECT 1 FROM public.courses c
       WHERE pg_temp.catalog_course_key(c.name) = pg_temp.catalog_course_key(r.name))) THEN
    RAISE EXCEPTION 'Course catalog coverage verification failed';
  END IF;
END $$;

-- Emit only after COMMIT, so no success JSON can precede a failed commit.
SELECT json_build_object('requested', 32,
  'created', (SELECT count(*) FROM catalog_created),
  'existing', (SELECT count(*) FROM catalog_existing),
  'inactiveExisting', (SELECT count(*) FROM catalog_existing WHERE has_inactive))::text AS catalog_result \gset
COMMIT;
\echo :catalog_result
