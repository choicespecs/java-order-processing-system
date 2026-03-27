# frontend

React 18 single-page app for submitting orders and tracking their status.

## Structure

```
frontend/
├── public/
│   └── index.html          — HTML shell
├── src/
│   ├── App.js              — Root component; owns submittedOrderId state
│   └── components/
│       ├── OrderForm.js    — Form to place an order (POST /api/orders)
│       └── OrderStatus.js  — Polls GET /api/orders/:id every 2 s until terminal status
├── package.json
├── nginx.conf              — Nginx config for production Docker build
└── Dockerfile              — Multi-stage: npm build → nginx serve
```

## Key behaviours

- **OrderForm** generates an idempotency key (`customerId-timestamp`) automatically on submit to prevent duplicate orders on retry.
- **OrderStatus** polls every 2 seconds and stops when `status` is `COMPLETED`, `FAILED`, or `COMPENSATED`.
- In development (`npm start`), `"proxy": "http://localhost:8080"` in `package.json` forwards `/api/*` calls to the orchestrator. In production Docker, nginx proxies `/api/` to `orchestrator-service:8080`.

## Running locally

```bash
cd frontend
npm install
npm start      # starts on http://localhost:3000
```

The orchestrator must be running on port 8080 for API calls to work.

## Status colour coding

| Status | Colour |
|---|---|
| COMPLETED | Green |
| FAILED / COMPENSATING | Red |
| COMPENSATED | Grey |
| All intermediate states | Amber |
