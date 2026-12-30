# Source from the repository root. Only load generated credentials and the optional Google sign-in flag.
while IFS='=' read -r name value; do
  case "$name" in
    CRM_GOOGLE_LOGIN)
      [[ "$value" == true || "$value" == false ]] || exit 1
      export CRM_GOOGLE_LOGIN="${CRM_GOOGLE_LOGIN:-$value}" ;;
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
