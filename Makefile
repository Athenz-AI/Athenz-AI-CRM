SHELL := /bin/bash
.SHELLFLAGS := -eu -o pipefail -c
.NOTPARALLEL:
.PHONY: bootstrap dev lint typecheck test test-integration test-e2e test-security test-ai-eval test-load build seed-demo migrate backup restore-test verify-milestone contract release security-scan staging-rehearsal

bootstrap:
	scripts/local-init.sh
	docker compose up -d --wait --wait-timeout 240
	scripts/local-check.sh
	source scripts/tooling-env.sh && cd apps/web && npm ci && npx --no-install playwright install --only-shell chromium
	$(MAKE) migrate seed-demo

migrate:
	source scripts/local-env.sh && scripts/maven.sh -B -ntp test '-Dtest=LocalData#migrated'

seed-demo:
	source scripts/local-env.sh && scripts/maven.sh -B -ntp test '-Dtest=LocalData#seed'

build:
	scripts/maven.sh -B -ntp package
	source scripts/tooling-env.sh && cd apps/web && npm run build

dev: build
	scripts/app.sh dev

lint:
	scripts/maven.sh -B -ntp clean test-compile
	source scripts/tooling-env.sh && cd apps/web && npm run lint
	for f in scripts/*.sh; do bash -n "$$f"; done

typecheck:
	source scripts/tooling-env.sh && cd apps/web && npm run typecheck
	scripts/maven.sh -B -ntp test-compile

test:
	scripts/maven.sh -B -ntp test
	source scripts/tooling-env.sh && cd apps/web && npm test

test-integration:
	source scripts/tooling-env.sh && cd apps/web && npm run build
	scripts/integration.sh

test-e2e: build
	scripts/app.sh test-e2e

test-security: test-integration
	scripts/local-check.sh
	source scripts/tooling-env.sh && cd apps/web && npm audit --audit-level=high

contract:
	python3 scripts/contract.py --check

verify-milestone: contract lint typecheck test-security
	python3 scripts/monitor_test.py
	source scripts/tooling-env.sh && cd apps/web && npm test
	CRM_PACKAGED=true scripts/app.sh test-e2e
	python3 scripts/evidence.py

.PHONY: release
release: verify-milestone
	scripts/security-scan.sh
	cd apps/api/target && sha256sum crm-*.jar > SHA256SUMS
	scripts/release-smoke.sh
	scripts/google-smoke.sh

security-scan:
	scripts/security-scan.sh

backup:
	scripts/backup.sh base

staging-rehearsal:
	scripts/staging-rehearsal.sh

restore-test:
	scripts/restore-test.sh

test-load:
	scripts/load-test.sh

test-ai-eval:
	@echo "Unavailable at M0. See ROADMAP.md for evaluation." >&2
	@exit 2
