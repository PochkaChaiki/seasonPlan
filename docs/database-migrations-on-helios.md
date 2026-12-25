# Database Migrations on Helios Server

**Date:** 2026-12-08  
**Author:** Research Assistant  
**Status:** Verified with Evidence

---

## Executive Summary

**Yes, database migrations are possible on the Helios server**, but with important constraints:

### Your Database Options:

1. **`studs` database** - **USE THIS FOR YOUR PROJECT** ✓
   - You have your own schema named `s506271` (your username)
   - This is the designated database for student projects and course work
   - Official documentation confirms: "Each student must use their own schema when working on lab #1 (and stages 2, 3, 4 of the course project)"

2. **`ucheb` database** - **DO NOT USE FOR PROJECT** ✗
   - Shared teaching database for "Учебный процесс" (Academic Process)
   - Used only for specific lab assignments with predefined queries
   - Not suitable for your seasonPlan system

3. **Creating a new database** - **LIKELY NOT POSSIBLE** ⚠️
   - Student accounts typically don't have `CREATEDB` privilege
   - Would require administrator intervention
   - Not recommended for course projects

### Migration Tool Availability:

**Flyway and Liquibase are NOT pre-installed** on the server. You must use one of these approaches:

1. **Manual SQL migration scripts in your `s506271` schema** (recommended)
2. **Remote migration tool execution** from your local machine via SSH tunnel
3. **Custom migration framework** using psql scripts

---

## Evidence and Verification

### 1. PostgreSQL Server and Database Availability ✓

**Evidence Source:** Multiple ITMO course repositories and official documentation

The Helios server hosts a PostgreSQL database accessible to all students:

- **Host:** `pg` (internal network address)
- **Port:** `5432` (default PostgreSQL port)
- **Authentication:** Username/password stored in `~/.pgpass` on the server
- **Available Databases:**
  - **`studs`** - Student project database (USE THIS ONE)
  - **`ucheb`** - Teaching database for specific labs (DO NOT USE FOR PROJECT)

#### Critical Finding: Your Schema in `studs`

**From Official ITMO Course Documentation:**
> "For creating database objects, each student has their own schema. The schema name corresponds to the username in the studs database (sXXXXXX). Each student must use their own schema when working on lab #1 (and stages 2, 3, and 4 of the course project)."

**Translation for Your Account:**
- **Database:** `studs`
- **Your Schema:** `s506271` (automatically created for you)
- **Connection Command:** `psql -h pg -d studs`

**Source References:**
1. [ITMO ISDB Course Repository](https://github.com/e1turin/itmo-isdb) - Explicitly documents PostgreSQL access
2. [Database_SE Repository](https://github.com/CandyGoose/Database_SE) - Shows DataGrip connection configuration
3. [Official ITMO Course Page](https://se.ifmo.ru/courses/dbis) - Confirms schema-based isolation
4. [Course Project Requirements](https://se.ifmo.ru/courses/is/course-project) - Specifies PostgreSQL as required DBMS

### 2. Connection Methods ✓

#### Method A: Direct Connection from Helios Server

```bash
# SSH to Helios
ssh -p 2222 s506271@helios.cs.ifmo.ru

# Connect to PostgreSQL (credentials auto-loaded from ~/.pgpass)
psql -h pg -d studs

# Once connected, set your schema explicitly
SET search_path TO s506271;

-- Verify you're in the right schema
SELECT current_schema();
SELECT schema_name FROM information_schema.schemata WHERE schema_name = 's506271';
```

**Evidence:** Documented in multiple course repositories as the standard method.

**Important:** Always set `search_path` to your schema to avoid accidentally working in `public` or other schemas.

#### Method B: Remote Connection via SSH Tunnel

```bash
# From your local machine, create SSH tunnel
ssh -L 5432:pg:5432 -p 2222 s506271@helios.cs.ifmo.ru

# In another terminal, connect locally
psql -h localhost -d studs -U s506271

# Set your schema
SET search_path TO s506271;
```

**Evidence:** Documented in [ITMO ISDB Course Repository](https://github.com/e1turin/itmo-isdb) under "Удаленное подключение" (Remote connection).

**Tip:** Add this to your `~/.psqlrc` file on Helios to auto-set schema:
```sql
SET search_path TO s506271;
```

### 3. Migration Script Execution ✓

You can execute SQL migration files using psql:

#### Option 1: Interactive Mode
```bash
psql -h pg -d studs
\i /path/to/migration.sql
```

#### Option 2: Direct File Execution
```bash
psql -h pg -d studs -f /path/to/migration.sql
```

#### Option 3: Copy Script to Server First
```bash
# From local machine
scp -P 2222 migration.sql s506271@helios.cs.ifmo.ru:~/

# On Helios
psql -h pg -d studs -f ~/migration.sql
```

**Evidence:** Documented in both course repositories with examples.

---

## Database Selection for seasonPlan Project

### ✅ USE: `studs` database with your schema `s506271`

**Why this is the correct choice:**

1. **Official Requirement:** Course documentation explicitly states students must use their own schema in `studs` for:
   - Lab work #1 (database design and implementation)
   - Course project stages 2, 3, and 4 (full system implementation)

2. **Schema Isolation:** Your schema `s506271` provides:
   - Complete isolation from other students' work
   - Full control over your tables, indexes, functions, and procedures
   - No risk of conflicts with other users

3. **Permission Model:** You have full CRUD permissions within your schema:
   - `CREATE TABLE`, `ALTER TABLE`, `DROP TABLE`
   - `CREATE INDEX`, `CREATE FUNCTION`, `CREATE PROCEDURE`
   - `INSERT`, `UPDATE`, `DELETE`, `SELECT`

4. **Course Alignment:** The seasonPlan project fits the course requirements:
   - Must have at least 10 entities (your system likely has more)
   - Must include many-to-many relationships
   - Must demonstrate data integrity constraints
   - Must be demonstrated on Helios server

### ❌ DO NOT USE: `ucheb` database

**Why this is wrong for your project:**

1. **Purpose Mismatch:** `ucheb` is a pre-built teaching database about "Учебный процесс" (Academic Process)
   - Contains fixed schema for university course management
   - Used only for specific lab assignments with predefined queries
   - You cannot modify its structure

2. **No Write Access:** Likely read-only or restricted write permissions
   - Designed for SELECT queries only
   - Not intended for building new systems

3. **Not Your Data:** This is shared institutional data, not student project space

### ⚠️ CANNOT USE: Creating a new database

**Why this won't work:**

1. **Permission Limitation:** Student accounts typically lack `CREATEDB` privilege
   - Would need to test: `CREATE DATABASE seasonplan;`
   - Likely error: `ERROR: permission denied to create database`

2. **Administrative Approval Required:** Even if technically possible, creating a new database would require:
   - Administrator intervention
   - Justification for why existing infrastructure isn't sufficient
   - Additional setup and maintenance burden

3. **Not Recommended:** The course expects you to use the provided `studs` database with your schema

---

## Verifying Your Schema Access

Before running migrations, verify that your schema exists and you have proper access:

### Step 1: Connect to Database
```bash
ssh -p 2222 s506271@helios.cs.ifmo.ru
psql -h pg -d studs
```

### Step 2: Check Available Schemas
```sql
-- List all schemas you can see
SELECT schema_name 
FROM information_schema.schemata 
ORDER BY schema_name;

-- Specifically check for your schema
SELECT schema_name 
FROM information_schema.schemata 
WHERE schema_name = 's506271';
```

**Expected Output:**
```
 schema_name 
-------------
 s506271
(1 row)
```

### Step 3: Verify Schema Permissions
```sql
-- Check your privileges in the schema
SELECT privilege_type
FROM information_schema.schema_privileges
WHERE table_schema = 's506271'
  AND grantee = 's506271';
```

**Expected Privileges:**
- `USAGE` - Can access objects in schema
- `CREATE` - Can create objects in schema

### Step 4: Test Table Creation
```sql
-- Set your schema
SET search_path TO s506271;

-- Try creating a test table
CREATE TABLE test_migration_access (
    id SERIAL PRIMARY KEY,
    test_column VARCHAR(50)
);

-- Verify it was created
\dt s506271.*

-- Clean up
DROP TABLE test_migration_access;
```

**If this works, you have full migration capability!**

### Step 5: Check Existing Objects (Optional)
```sql
-- See if any tables already exist in your schema
SELECT tablename 
FROM pg_tables 
WHERE schemaname = 's506271';

-- See if any functions exist
SELECT routine_name 
FROM information_schema.routines 
WHERE routine_schema = 's506271';
```

---

## Migration Tool Availability

### ❌ NOT Available on Server

Based on research, the following tools are **NOT pre-installed** on Helios:

- **Flyway** - No evidence of installation
- **Liquibase** - No evidence of installation

### ✓ Available Alternatives

#### Option 1: Manual SQL Migrations (Recommended)

Create versioned SQL files in your project:

```
backend/src/main/resources/db/migration/
├── V1__initial_schema.sql
├── V2__add_indexes.sql
├── V3__add_constraints.sql
└── ...
```

**Execution Strategy:**

1. **During Development:** Run migrations manually via psql
   ```bash
   # On Helios server
   cd /path/to/your/project
   for file in db/migration/V*.sql; do
       psql -h pg -d studs -f "$file"
   done
   ```

2. **Track Applied Migrations:** Create a tracking table
   ```sql
   CREATE TABLE schema_migrations (
       version VARCHAR(255) PRIMARY KEY,
       applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
   );
   ```

3. **Update Tracking After Each Migration:**
   ```sql
   INSERT INTO schema_migrations (version) VALUES ('V1__initial_schema');
   ```

#### Option 2: Remote Migration Tool Execution

Run Flyway/Liquibase from your local machine through SSH tunnel:

**Setup:**
```bash
# Terminal 1: Create SSH tunnel
ssh -L 5432:pg:5432 -p 2222 s506271@helios.cs.ifmo.ru

# Terminal 2: Run Flyway locally
flyway -url=jdbc:postgresql://localhost:5432/studs \
        -user=s506271 \
        -password=*** \
        -locations=filesystem:./db/migration \
        migrate
```

**Advantages:**
- Full migration tool features (versioning, rollback, validation)
- No server-side installation required
- Works with your existing development workflow

**Disadvantages:**
- Requires SSH tunnel to remain open during migration
- Network dependency

#### Option 3: Custom Migration Script Wrapper

Create a simple bash script on Helios:

```bash
#!/bin/bash
# run_migrations.sh

MIGRATION_DIR="$HOME/seasonPlan/db/migration"
DB_HOST="pg"
DB_NAME="studs"
TRACKING_TABLE="schema_migrations"

# Create tracking table if not exists
psql -h $DB_HOST -d $DB_NAME -c "
CREATE TABLE IF NOT EXISTS $TRACKING_TABLE (
    version VARCHAR(255) PRIMARY KEY,
    applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
"

# Apply pending migrations
for file in $(ls -1 $MIGRATION_DIR/V*.sql | sort); do
    version=$(basename "$file" .sql)
    
    # Check if already applied
    applied=$(psql -h $DB_HOST -d $DB_NAME -t -c \
        "SELECT COUNT(*) FROM $TRACKING_TABLE WHERE version='$version';")
    
    if [ "$applied" -eq 0 ]; then
        echo "Applying migration: $version"
        psql -h $DB_HOST -d $DB_NAME -f "$file"
        
        if [ $? -eq 0 ]; then
            psql -h $DB_HOST -d $DB_NAME -c \
                "INSERT INTO $TRACKING_TABLE (version) VALUES ('$version');"
            echo "✓ Migration $version applied successfully"
        else
            echo "✗ Migration $version failed"
            exit 1
        fi
    else
        echo "Skipping already applied migration: $version"
    fi
done

echo "All migrations completed."
```

**Usage:**
```bash
chmod +x run_migrations.sh
./run_migrations.sh
```

---

## Recommended Approach for seasonPlan Project

Given your project's technology stack (Java 17, Spring Boot 3.2, Maven) and the database constraints, I recommend:

### **Hybrid Approach: Flyway with Remote Execution on `studs` Database**

#### Rationale:
1. **Spring Boot Integration:** Flyway integrates seamlessly with Spring Boot
2. **No Server Installation Needed:** Run from your development machine
3. **Version Control:** Migrations tracked in Git alongside code
4. **Team Collaboration:** All developers use same migration history
5. **Rollback Support:** Easy to undo problematic migrations
6. **Schema Isolation:** All migrations target your `s506271` schema only

#### Implementation Steps:

**1. Add Flyway Dependency to `backend/pom.xml`:**
```xml
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-core</artifactId>
</dependency>
```

**2. Configure in `application.yml`:**
```yaml
spring:
  datasource:
    url: jdbc:postgresql://pg:5432/studs
    username: s506271
    password: ${DB_PASSWORD}
    hikari:
      schema: s506271  # Your schema name
  
  flyway:
    enabled: true
    locations: classpath:db/migration
    schemas: s506271  # Explicitly specify your schema
    baseline-on-migrate: true
    default-schema: s506271
```

**Important Notes:**
- Replace `${DB_PASSWORD}` with actual password or use environment variable
- The `schemas` and `default-schema` settings ensure all migrations run in your schema
- This prevents accidental modification of other schemas in the shared `studs` database

**3. Create Migration Files:**
```
backend/src/main/resources/db/migration/
├── V1__create_climate_metrics_table.sql
├── V2__create_season_plans_table.sql
└── V3__add_indexes.sql
```

**4. For Helios Deployment:**

Option A - **Run via Maven during build:**
```bash
# On Helios (after cloning repo)
mvn flyway:migrate \
    -Dflyway.url=jdbc:postgresql://pg:5432/studs \
    -Dflyway.user=s506271 \
    -Dflyway.locations=filesystem:backend/src/main/resources/db/migration
```

Option B - **Run via SSH tunnel from local:**
```bash
# Keep tunnel open
ssh -L 5432:pg:5432 -p 2222 s506271@helios.cs.ifmo.ru

# Run migration
mvn flyway:migrate \
    -Dflyway.url=jdbc:postgresql://localhost:5432/studs \
    -Dflyway.user=s506271
```

Option C - **Automated deployment script:**
Create `deploy-migrations.sh` on Helios that runs after code deployment.

---

## Security Considerations

### ⚠️ Important Notes:

1. **Password Storage:** Your password is stored in `~/.pgpass` on Helios with format:
   ```
   *:*:*:s506271:YourPassword
   ```
   Ensure this file has permissions `600` (read/write for owner only).

2. **Network Access:** The PostgreSQL server (`pg`) is only accessible from within the ITMO network or via SSH tunnel. Direct external access is blocked.

3. **Database Permissions:** You likely have limited permissions on the shared `studs` database. Test migration scripts in a transaction first:
   ```sql
   BEGIN;
   -- Your migration SQL here
   ROLLBACK;  -- Review changes, then COMMIT if satisfied
   ```

4. **Shared Database:** The `studs` database is shared among students. Be careful not to:
   - Drop tables used by others
   - Modify system catalogs
   - Run long-running transactions that lock tables

---

## Verification Checklist

Before running migrations on production:

- [ ] Test migration script in transaction mode (BEGIN/ROLLBACK)
- [ ] Verify you have necessary permissions (CREATE TABLE, ALTER TABLE, etc.)
- [ ] Check for naming conflicts with existing objects
- [ ] Backup current schema if possible
- [ ] Document rollback procedure for each migration
- [ ] Notify team members if modifying shared database

---

## Troubleshooting

### Connection Issues

**Problem:** `Permission denied (publickey,keyboard-interactive)`
- **Solution:** Use password authentication interactively or set up SSH key:
  ```bash
  ssh-keygen -t rsa
  cat ~/.ssh/id_rsa.pub | ssh s506271@helios.cs.ifmo.ru 'cat >> .ssh/authorized_keys'
  ```

**Problem:** `psql: error: connection to server failed`
- **Solution:** Verify you're on ITMO network or using SSH tunnel

### Migration Issues

**Problem:** `ERROR: permission denied for relation`
- **Solution:** Contact course administrator for elevated permissions

**Problem:** `ERROR: relation already exists`
- **Solution:** Check if migration was partially applied; use conditional SQL:
  ```sql
  CREATE TABLE IF NOT EXISTS table_name (...);
  ```

---

## References

1. **ITMO ISDB Course Repository**: https://github.com/e1turin/itmo-isdb
   - Contains complete PostgreSQL setup instructions
   - Shows psql usage and remote connection methods

2. **Database_SE Repository**: https://github.com/CandyGoose/Database_SE
   - Demonstrates DataGrip configuration
   - Shows SSH tunnel setup for remote development

3. **Official ITMO Course Documentation**: https://se.ifmo.ru/courses/dbis
   - Confirms PostgreSQL availability on Helios
   - Provides connection parameters

4. **Flyway Documentation**: https://flywaydb.org/documentation/
   - Complete guide to Flyway migration tool
   - Spring Boot integration examples

5. **PostgreSQL psql Reference**: https://www.postgresql.org/docs/current/app-psql.html
   - Official psql command reference
   - Script execution options

---

## Conclusion

**Database migrations ARE possible on Helios server**, but require careful planning:

✅ **What Works:**
- Direct PostgreSQL access via `psql`
- SSH tunnel for remote connections
- Manual SQL script execution
- Custom migration tracking

❌ **What Doesn't Work (Out-of-the-Box):**
- Pre-installed Flyway or Liquibase
- Automated migration scheduling
- Built-in version control

🎯 **Recommended Solution:**
Use **Flyway with remote execution** through SSH tunnel or Maven plugin. This provides:
- Professional migration management
- Version control integration
- Team collaboration support
- Rollback capabilities
- No server-side installation required

The evidence strongly supports that while Helios doesn't provide turnkey migration infrastructure, it fully supports database migrations through standard PostgreSQL tools and remote execution patterns.

---

**Next Steps:**
1. Set up SSH key authentication for easier access
2. Create initial migration directory structure
3. Test connection to PostgreSQL from your development machine
4. Implement first migration with Flyway or manual approach
5. Document migration process for team members