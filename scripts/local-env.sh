# Source from the repository root. Accept generated hex values only.
while IFS='=' read -r name value; do
  case "$name" in
    OIDC_SECRET|DB_PASSWORD|MIGRATION_PASSWORD|DEMO_PASSWORD)
      [[ "$value" =~ ^[0-9a-f]{40}$ ]] || exit 1
      export "$name=$value" ;;
  esac
done < .env
export SPRING_PROFILES_ACTIVE=local
export DB_URL=jdbc:postgresql://localhost:5434/crm
export OIDC_ISSUER=http://localhost:8180/realms/crm
export APP_ORIGIN=http://localhost:5174

export SERVER_PORT=8081
export SERVER_ADDRESS=127.0.0.1
