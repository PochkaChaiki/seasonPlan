# Quick Start: Database Migrations on Helios

## Your Database Configuration

| Parameter | Value |
|-----------|-------|
| **Database** | `studs` |
| **Schema** | `s506271` (your username) |
| **Host** | `pg` (from Helios) or `localhost` (via SSH tunnel) |
| **Port** | `5432` |
| **User** | `s506271` |
| **Password** | Stored in `~/.pgpass` on Helios |

## Quick Connection Test

### Option 1: Direct from Helios
```bash
ssh -p 2222 s506271@helios.cs.ifmo.ru
psql -h pg -d studs
SET search_path TO s506271;
SELECT current_schema();  -- Should show: s506271
```

### Option 2: Via SSH Tunnel (from Windows)
```powershell
# Terminal 1: Create tunnel
ssh -L 5432:pg:5432 -p 2222 s506271@helios.cs.ifmo.ru

# Terminal 2: Connect locally
psql -h localhost -d studs -U s506271
SET search_path TO s506271;
```

## Verify Schema Access

```sql
-- Check your schema exists
SELECT schema_name FROM information_schema.schemata 
WHERE schema_name = 's506271';

-- Test table creation
CREATE TABLE test_access (id SERIAL PRIMARY KEY);
DROP TABLE test_access;
```

If both commands work, you're ready for migrations!

## Recommended Migration Setup

### 1. Add Flyway to `backend/pom.xml`
```xml
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-core</artifactId>
</dependency>
```

### 2. Configure `application.yml`
```yaml
spring:
  datasource:
    url: jdbc:postgresql://pg:5432/studs
    username: s506271
    password: ***
  
  flyway:
    enabled: true
    locations: classpath:db/migration
    schemas: s506271
    default-schema: s506271
    baseline-on-migrate: true
```

### 3. Create Migration Directory
```
backend/src/main/resources/db/migration/
├── V1__create_season_plans_table.sql
├── V2__create_climate_metrics_table.sql
└── V3__add_indexes.sql
```

### 4. Run Migrations

**Option A: From Helios (after deploying code)**
```bash
cd /path/to/seasonPlan/backend
mvn flyway:migrate \
  -Dflyway.url=jdbc:postgresql://pg:5432/studs \
  -Dflyway.user=s506271 \
  -Dflyway.schemas=s506271
```

**Option B: From Local Machine (via SSH tunnel)**
```bash
# Keep tunnel open in terminal 1
ssh -L 5432:pg:5432 -p 2222 s506271@helios.cs.ifmo.ru

# Run migration in terminal 2
cd X:/projects/seasonPlan/backend
mvn flyway:migrate \
  -Dflyway.url=jdbc:postgresql://localhost:5432/studs \
  -Dflyway.user=s506271 \
  -Dflyway.schemas=s506271
```

## Example Migration File

**`V1__create_season_plans_table.sql`:**
```sql
-- Create season_plans table in s506271 schema
CREATE TABLE s506271.season_plans (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    
    CONSTRAINT valid_date_range CHECK (end_date > start_date)
);

-- Add comment
COMMENT ON TABLE s506271.season_plans IS 'Season planning data for seasonPlan system';
```

## Important Notes

### ✅ DO:
- Always use schema `s506271` for all your objects
- Prefix table names with schema: `s506271.table_name`
- Set `search_path` before running queries
- Test migrations in transaction mode first
- Version control all migration files

### ❌ DON'T:
- Use database `ucheb` (it's for different labs)
- Try to create new databases (likely no permissions)
- Modify objects outside your schema
- Run migrations without testing first
- Share migration files between team members without review

## Troubleshooting

### "Permission denied for relation"
- **Cause:** Trying to access objects outside your schema
- **Fix:** Ensure all tables are in `s506271` schema

### "Schema does not exist"
- **Cause:** Schema wasn't created automatically
- **Fix:** Contact course administrator or check if you need to run initial setup script

### "Connection refused"
- **Cause:** Not on ITMO network or SSH tunnel not active
- **Fix:** Use SSH tunnel or connect from Helios directly

### "Password authentication failed"
- **Cause:** Wrong password or `~/.pgpass` not configured
- **Fix:** Check `cat ~/.pgpass` on Helios to verify credentials

## Next Steps

1. ✅ Verify schema access (see "Verify Schema Access" section above)
2. ✅ Set up Flyway in your project
3. ✅ Create first migration file
4. ✅ Test migration on development database
5. ✅ Document migration process for team
6. ✅ Set up automated migration execution for deployment

## References

- Full guide: `docs/database-migrations-on-helios.md`
- ITMO course page: https://se.ifmo.ru/courses/dbis
- Flyway documentation: https://flywaydb.org/documentation/
- PostgreSQL psql reference: https://www.postgresql.org/docs/current/app-psql.html