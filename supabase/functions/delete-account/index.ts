// Deploy with Supabase CLI after setting SUPABASE_URL, SUPABASE_ANON_KEY and
// SUPABASE_SERVICE_ROLE_KEY as Edge Function secrets. Never ship the service key in Android.
const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return new Response("Method not allowed", { status: 405, headers: corsHeaders });

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!supabaseUrl || !anonKey || !serviceKey) {
    return Response.json({ error: "Account deletion service is not configured." }, { status: 503, headers: corsHeaders });
  }

  const authorization = req.headers.get("Authorization");
  if (!authorization?.startsWith("Bearer ")) {
    return Response.json({ error: "Sign in before requesting account deletion." }, { status: 401, headers: corsHeaders });
  }

  const userResponse = await fetch(`${supabaseUrl}/auth/v1/user`, {
    headers: { apikey: anonKey, Authorization: authorization },
  });
  if (!userResponse.ok) return Response.json({ error: "Your session is invalid. Sign in again." }, { status: 401, headers: corsHeaders });
  const user = await userResponse.json();
  if (!user?.id) return Response.json({ error: "Could not verify account." }, { status: 401, headers: corsHeaders });

  const adminHeaders = { apikey: serviceKey, Authorization: `Bearer ${serviceKey}` };
  async function removeUserStorage(bucket: string, prefix: string, ownerFolder?: string): Promise<void> {
    const listing = await fetch(`${supabaseUrl}/storage/v1/object/list/${bucket}`, {
      method: "POST",
      headers: { ...adminHeaders, "Content-Type": "application/json" },
      body: JSON.stringify({ prefix, limit: 1000, offset: 0 }),
    });
    if (!listing.ok) throw new Error(`Could not list storage bucket ${bucket} for account cleanup.`);
    const entries = await listing.json();
    const files: string[] = [];
    for (const entry of entries) {
      const path = prefix ? `${prefix}/${entry.name}` : entry.name;
      if (entry.id || entry.metadata) {
        if (!ownerFolder || path.split("/").includes(ownerFolder)) files.push(path);
      } else {
        await removeUserStorage(bucket, path, ownerFolder);
      }
    }
    if (files.length) {
      const removal = await fetch(`${supabaseUrl}/storage/v1/object/${bucket}`, {
        method: "DELETE",
        headers: { ...adminHeaders, "Content-Type": "application/json" },
        body: JSON.stringify({ prefixes: files }),
      });
      if (!removal.ok) throw new Error(`Could not remove stored media from ${bucket}.`);
    }
  }

  // Public uploads live under the user's UUID folder. Chat uploads are nested
  // as conversation-id/user-id/file, so scan that bucket for the owner folder.
  await removeUserStorage("public-media", user.id);
  await removeUserStorage("chat-media", "", user.id);

  const deletion = await fetch(`${supabaseUrl}/auth/v1/admin/users/${user.id}`, {
    method: "DELETE",
    headers: adminHeaders,
  });
  if (!deletion.ok) {
    const detail = await deletion.text();
    return Response.json({ error: "Account deletion failed.", detail }, { status: 500, headers: corsHeaders });
  }
  return new Response(null, { status: 204, headers: corsHeaders });
});
