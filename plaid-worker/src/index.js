const JSON_HEADERS = { "content-type": "application/json; charset=utf-8" };
const MAX_BODY_BYTES = 16 * 1024;

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: JSON_HEADERS,
  });
}

function sameSecret(left, right) {
  if (!left || !right) return false;
  let difference = left.length ^ right.length;
  const size = Math.max(left.length, right.length);
  for (let i = 0; i < size; i += 1) {
    difference |= (left.charCodeAt(i) || 0) ^ (right.charCodeAt(i) || 0);
  }
  return difference === 0;
}

async function readBody(request) {
  const length = Number(request.headers.get("content-length") || 0);
  if (length > MAX_BODY_BYTES) throw new Error("Request is too large.");
  const body = await request.text();
  if (new TextEncoder().encode(body).length > MAX_BODY_BYTES) {
    throw new Error("Request is too large.");
  }
  try {
    return JSON.parse(body);
  } catch {
    throw new Error("Request body must be JSON.");
  }
}

function plaidHost(env) {
  if (env.PLAID_ENV === "production") return "https://production.plaid.com";
  return "https://sandbox.plaid.com";
}

async function plaidRequest(env, path, fields) {
  const response = await fetch(`${plaidHost(env)}${path}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      client_id: env.PLAID_CLIENT_ID,
      secret: env.PLAID_SECRET,
      ...fields,
    }),
  });
  const payload = await response.json().catch(() => ({}));
  if (!response.ok) {
    // Return only Plaid's short error code. Never echo the request body, which can contain tokens.
    return json({ error: "Plaid request failed.", error_code: payload.error_code || "UNKNOWN" }, 502);
  }
  return payload;
}

function validToken(value, name) {
  if (typeof value !== "string" || value.length < 8 || value.length > 4096) {
    throw new Error(`${name} is missing or invalid.`);
  }
  return value;
}

export default {
  async fetch(request, env) {
    if (request.method !== "POST") return json({ error: "POST required." }, 405);

    const url = new URL(request.url);
    if (!url.pathname.startsWith("/api/")) return json({ error: "Not found." }, 404);

    if (!env.PLAID_CLIENT_ID || !env.PLAID_SECRET || !env.APP_GATE_TOKEN) {
      return json({ error: "Plaid Worker secrets are not configured." }, 503);
    }

    const authorization = request.headers.get("authorization") || "";
    const supplied = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
    if (!sameSecret(supplied, env.APP_GATE_TOKEN)) return json({ error: "Unauthorized." }, 401);

    let body;
    try {
      body = await readBody(request);
    } catch (error) {
      return json({ error: error.message }, 400);
    }

    try {
      if (url.pathname === "/api/link-token") {
        if (typeof body.client_user_id !== "string" || body.client_user_id.length > 128) {
          throw new Error("Client user ID is missing or invalid.");
        }
        const result = await plaidRequest(env, "/link/token/create", {
          user: { client_user_id: body.client_user_id },
          client_name: "Gig Budget",
          // Plaid documents Transactions as the companion product for personal-finance balance
          // display. Gig Budget requests only the live balance endpoint, not transaction history.
          products: ["transactions"],
          country_codes: ["US"],
          language: "en",
          android_package_name: env.ANDROID_PACKAGE_NAME || "com.steven.nightlybudget",
        });
        if (result instanceof Response) return result;
        return json({ link_token: result.link_token });
      }

      if (url.pathname === "/api/exchange") {
        const publicToken = validToken(body.public_token, "Public token");
        const result = await plaidRequest(env, "/item/public_token/exchange", {
          public_token: publicToken,
        });
        if (result instanceof Response) return result;
        return json({ access_token: result.access_token, item_id: result.item_id });
      }

      if (url.pathname === "/api/balance") {
        const accessToken = validToken(body.access_token, "Access token");
        const result = await plaidRequest(env, "/accounts/balance/get", {
          access_token: accessToken,
        });
        if (result instanceof Response) return result;
        const accounts = (result.accounts || []).map((account) => ({
          account_id: account.account_id,
          name: account.name,
          mask: account.mask,
          type: account.type,
          subtype: account.subtype,
          balances: {
            available: account.balances?.available ?? null,
            current: account.balances?.current ?? null,
            iso_currency_code: account.balances?.iso_currency_code ?? null,
            unofficial_currency_code: account.balances?.unofficial_currency_code ?? null,
          },
        }));
        return json({ accounts });
      }

      if (url.pathname === "/api/remove") {
        const accessToken = validToken(body.access_token, "Access token");
        const result = await plaidRequest(env, "/item/remove", { access_token: accessToken });
        if (result instanceof Response) return result;
        return json({ removed: true });
      }

      return json({ error: "Not found." }, 404);
    } catch (error) {
      return json({ error: error.message || "Invalid request." }, 400);
    }
  },
};
