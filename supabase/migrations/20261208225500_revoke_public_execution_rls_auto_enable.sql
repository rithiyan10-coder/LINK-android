-- This event-trigger helper is not a client RPC. Keep execution limited to the owner/service role.
REVOKE EXECUTE ON FUNCTION public.rls_auto_enable() FROM PUBLIC, anon, authenticated;
