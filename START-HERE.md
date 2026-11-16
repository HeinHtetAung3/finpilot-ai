# Start Here — FinPilot AI in Claude Code

## Setup
1. Extract this package to the root of a new folder named `finpilot-ai`.
2. Open that folder in VS Code.
3. Confirm Java 21, Node.js LTS, Docker, Git and Claude Code are installed.
4. In the VS Code integrated terminal run `claude`.
5. Paste the prompt below.

## First Claude Code prompt

Read `CLAUDE.md` and all files in `docs/`. You are my senior full-stack engineer and mentor for FinPilot AI.

First, summarize the product goal, MVP scope, business rules, architecture and security boundaries in your own words. Identify contradictions or important unconfirmed rules. Inspect the repository and installed developer tools, then prepare a precise **Phase 1 implementation plan** with the files you intend to create and acceptance criteria.

**Planning only:** do not install packages, scaffold the app, edit files or run destructive commands until I approve the plan. Do not implement features outside Phase 1. Keep the plan portfolio-oriented and explain major decisions.

## After reviewing and approving its plan

Implement Phase 1 in small verified slices. Begin with backend scaffold and a health endpoint, then frontend scaffold, Docker PostgreSQL, initial Flyway schema and connectivity. After each slice report files changed, commands run, actual test output and any blockers. Do not build supplier, invoice, matching or AI features yet.

## Verify
- Local PostgreSQL starts and is accessible to backend.
- Flyway migration executes from empty database.
- Spring Boot health endpoint responds.
- React frontend loads and can call API.
- Unit/smoke tests pass.
- No secrets have been committed.
