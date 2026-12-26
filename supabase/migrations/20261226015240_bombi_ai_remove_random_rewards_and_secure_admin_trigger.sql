REVOKE EXECUTE ON FUNCTION public.rls_auto_enable() FROM PUBLIC, anon, authenticated;
DROP FUNCTION IF EXISTS public.bombi_ai_roll_daily(text);
