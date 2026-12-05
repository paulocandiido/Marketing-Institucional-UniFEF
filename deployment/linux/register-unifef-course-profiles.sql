\set ON_ERROR_STOP on
BEGIN;
SET LOCAL ROLE unifef_runtime;
SET LOCAL search_path = pg_catalog, public;
SET LOCAL lock_timeout = '8s';
SET LOCAL statement_timeout = '30s';

LOCK TABLE public.courses IN SHARE MODE;
LOCK TABLE public.instagram_accounts IN SHARE ROW EXCLUSIVE MODE;
SELECT id AS registrant FROM public.app_users
WHERE username = 'paulo.candido' AND active AND NOT activation_pending AND role = 'MANAGEMENT'
FOR SHARE \gset

WITH requested AS (
    SELECT key AS username, value AS name FROM jsonb_each_text(:'catalog'::jsonb)
), courses_by_name AS (
    SELECT lower(btrim(regexp_replace(regexp_replace(normalize(name, NFD),
               U&'[\0300-\036f]', '', 'g'), '[[:space:]]+', ' ', 'g'))) AS course_key,
           count(*) AS matches, (array_agg(id))[1] AS id, bool_and(active) AS active
    FROM public.courses GROUP BY 1
), selected AS (
    SELECT r.*, c.id AS course_id,
           CASE WHEN c.id IS NULL THEN 'curso ausente'
                WHEN c.matches <> 1 THEN 'nome de curso ambiguo'
                WHEN NOT c.active THEN 'curso inativo'
                WHEN p.id IS NULL THEN 'novo'
                WHEN p.course_id IS DISTINCT FROM c.id OR p.account_type <> 'COURSE' THEN 'perfil vinculado a outro destino'
                WHEN NOT p.active THEN 'perfil inativo'
                ELSE 'existente' END AS result
    FROM requested r
    LEFT JOIN courses_by_name c ON c.course_key = lower(regexp_replace(normalize(r.name, NFD), U&'[\0300-\036f]', '', 'g'))
    LEFT JOIN public.instagram_accounts p ON p.username = r.username
), added AS (
    INSERT INTO public.instagram_accounts
        (id, account_type, course_id, username, display_name, active, registered_by, created_at, version)
    SELECT gen_random_uuid(), 'COURSE', course_id, username, name, true, :'registrant', now(), 0
    FROM selected WHERE result = 'novo'
    RETURNING id, course_id, username
), logged AS (
    INSERT INTO public.audit_logs (id, actor_id, action, resource_type, resource_id, details, created_at)
    SELECT gen_random_uuid(), :'registrant', 'INSTAGRAM_ACCOUNT_REGISTERED', 'INSTAGRAM_ACCOUNT', id,
           'type=COURSE; courseId=' || course_id || '; username=' || username, now() FROM added
    RETURNING resource_id
)
SELECT json_build_object('database', current_database(), 'created', (SELECT count(*) FROM logged),
    'existing', count(*) FILTER (WHERE result = 'existente'),
    'profiles', json_object_agg(username, result ORDER BY username))::text AS receipt FROM selected \gset
COMMIT;
\echo :receipt
