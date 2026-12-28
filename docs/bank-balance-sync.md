# Plaid bank balance sync

Gig Budget's bank connection uses Plaid Link on Android and a small private Cloudflare Worker for Plaid API calls. The Plaid API secret stays in the Worker; linked-item access tokens are encrypted in the app's private storage and are never included in budget exports or restore points.

The first version is for a single owner's personal use. It calls Plaid only when you connect an institution or tap **Refresh balances**. It does not run background balance requests or fetch transaction history. Link includes Plaid's Transactions product as the companion for this personal-finance balance use case, but the Worker calls only `/accounts/balance/get` and never requests transaction history. Plaid's Trial plan can support up to 10 production Items for eligible new US/Canada developer accounts. On paid Production, Plaid's Balance product is billed per successful request and Transactions is billed monthly per active Item; the exact rates are shown in the Plaid Dashboard. Refreshes are deliberately user initiated.

## Plaid dashboard setup

1. Create a Plaid developer account and use the Sandbox API keys first.
2. In Plaid Dashboard, register `com.steven.nightlybudget` under **Build → API → Allowed Android package names**.
3. For real bank connections, request the free Trial plan if the account is eligible. Use its Production API keys and keep `PLAID_ENV` set to `production`. Sandbox uses mock accounts only.

## Deploy the Worker

Install Wrangler and log in to Cloudflare, then run these commands from `plaid-worker/`:

```sh
npm install --global wrangler
wrangler login
openssl rand -hex 32
wrangler secret put PLAID_CLIENT_ID
wrangler secret put PLAID_SECRET
wrangler secret put APP_GATE_TOKEN
wrangler deploy
```

When prompted, paste the corresponding Plaid credential or the random gate token. Keep the gate token private. Set the Worker environment in `wrangler.toml` before deploying:

- `PLAID_ENV = "sandbox"` for fake test accounts.
- `PLAID_ENV = "production"` for real accounts after Plaid grants Production/Trial access.

The deployed Worker URL will look like `https://gig-budget-plaid.<your-account>.workers.dev`.

## Connect in Gig Budget

Release builds show **Bank balances** only on a phone that already has the private connection configured (or linked banks); a fresh release install keeps the card hidden, because there is no shared public Plaid service yet. Debug builds show the setup for testing.

On **Money**, open **Bank balances → Set up secure connection**. Enter the Worker URL and the `APP_GATE_TOKEN` you created. Do not enter the Plaid `client_id` or `secret` in the app.

Tap **Connect bank**, finish Plaid Link, then use **Refresh balances** when you want a live reading. The screen shows available and current balances separately. Plaid only refreshes when asked. Assign each USD cash account to a Gig Budget balance, or leave it **Plaid only**. Plaid-only accounts remain visible but do not change budget totals or bill set-aside. **Sync assigned accounts to Money** replaces only the selected balances with the assigned available totals; the change is recorded in Money history and can be undone. Changing an assignment affects later syncs only. If you remove the last account assigned to a Money balance, its previous synced value stays there until you edit it in Money.

## Uber and Lyft backup funds

The **Money → Backup funds** card manually tracks the available limit shown in Uber Backup Balance or Lyft Balance Protection. Recording an advance adds the borrowed amount to the chosen Money balance and records it as debt, not earnings. Record repayments when they are withheld. When the app has a weekly payout waiting, **Withheld from the … payout** is checked by default: the debt, the pending payout and the platform balance all go down by the amount withheld, and **Payout history** counts the withheld amount beside the transfer that landed, so a payout that arrived short by the repayment agrees with the nights. Clear the box and pick **Paid from** to reduce another Money account and the debt instead. If the Money balance already reflects the repayment, select **Already reflected in Money** so only the debt is reduced. Gig Budget does not request advances or read repayment activity from Uber or Lyft. Outstanding borrowed amounts do not back bill set-aside.

Use **Disconnect** on a linked institution before removing the app or clearing its data. Disconnect calls Plaid's `/item/remove` endpoint before deleting the local encrypted token. If the request fails, the app keeps the connection so you can retry.

## Production note and public-launch path

This private Worker uses one shared gate token and does not store linked-item tokens server-side. Treat it as a personal integration; do not publish the gate token or deploy this Worker as a shared service for other drivers.

Before a public Plaid launch can serve other drivers, these steps are still open and none is done by this repo alone:

1. Replace the shared gate token with per-user authentication and account ownership on the Worker, so one driver cannot read another driver's items.
2. Store linked-item access tokens server-side per user (encrypted), or issue short-lived tokens; keep the app-side encrypted vault as a cache only.
3. Add server-side consent revocation and reliable Item removal, plus rate limits and abuse logging.
4. Complete Plaid Production approval for the public use case, including the Production agreement and billing.
5. Publish per-user privacy policy and data-deletion terms, and finish Play Data Safety for the Plaid SDK.
6. Add production monitoring and a support path for failed or stale connections before enabling the card for new release installs.

Until those are complete, the card stays hidden in release builds unless the phone already saved the private setup.
