import { createClient } from "npm:@supabase/supabase-js@2";

const enc = new TextEncoder();
const b64url = (input: Uint8Array | string) => {
  const bytes = typeof input === "string" ? enc.encode(input) : input;
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
};

async function accessToken(serviceAccount: any): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const header = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64url(JSON.stringify({
    iss: serviceAccount.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const unsigned = `${header}.${claims}`;
  const pem = serviceAccount.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const key = await crypto.subtle.importKey("pkcs8", Uint8Array.from(atob(pem), c => c.charCodeAt(0)), { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const signature = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, enc.encode(unsigned)));
  const assertion = `${unsigned}.${b64url(signature)}`;
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
  });
  if (!response.ok) throw new Error(`Google OAuth failed: ${response.status}`);
  return (await response.json()).access_token;
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return new Response("Method not allowed", { status: 405 });
  const hookSecret = Deno.env.get("PUSH_WEBHOOK_SECRET");
  if (!hookSecret || req.headers.get("x-webhook-secret") !== hookSecret) return new Response("Unauthorized", { status: 401 });
  try {
    const payload = await req.json();
    const record = payload.record ?? payload;
    const recipientId = record.recipient_id;
    if (!recipientId) return Response.json({ skipped: true });
    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
    const { data: tokens, error } = await supabase.from("device_push_tokens").select("fcm_token").eq("user_id", recipientId);
    if (error) throw error;
    if (!tokens?.length) return Response.json({ sent: 0 });
    const serviceAccount = JSON.parse(Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON")!);
    const bearer = await accessToken(serviceAccount);
    const title = "LINK";
    const body = record.body || "You have a new activity.";
    const results = await Promise.all(tokens.map(async ({ fcm_token }) => {
      const result = await fetch(`https://fcm.googleapis.com/v1/projects/${serviceAccount.project_id}/messages:send`, {
        method: "POST",
        headers: { authorization: `Bearer ${bearer}`, "content-type": "application/json" },
        body: JSON.stringify({ message: { token: fcm_token, notification: { title, body }, data: { type: record.type || "activity", entity_id: record.entity_id || "" }, android: { priority: "HIGH" } } }),
      });
      if (result.status === 404 || result.status === 400) {
        await supabase.from("device_push_tokens").delete().eq("fcm_token", fcm_token);
      }
      return result.ok;
    }));
    return Response.json({ sent: results.filter(Boolean).length, total: results.length });
  } catch (error) {
    return Response.json({ error: String(error) }, { status: 500 });
  }
});
