package local.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

@Repository
class PlatformStore {
    enum Table { SERVICE, SPACE, RESOURCE, MEMBER, EVENT }

    private final String url;
    private final ObjectMapper json;

    PlatformStore(ObjectMapper json, @Value("${platform.data-path}") String dataPath)
            throws IOException, SQLException {
        this.json = json;
        Path path = Path.of(dataPath).toAbsolutePath().normalize();
        Files.createDirectories(path.getParent());
        url = "jdbc:sqlite:" + path;
        try (Connection db = open(); var statement = db.createStatement()) {
            for (Table table : Table.values()) {
                statement.execute("CREATE TABLE IF NOT EXISTS " + table +
                        " (id TEXT PRIMARY KEY, owner_key TEXT NOT NULL, document TEXT NOT NULL)");
                statement.execute("CREATE INDEX IF NOT EXISTS idx_" + table +
                        "_owner ON " + table + "(owner_key)");
            }
        }
    }

    <T> T read(Function<Session, T> operation) {
        try (Connection db = open()) {
            db.setAutoCommit(false);
            T value = operation.apply(new Session(db));
            db.commit();
            return value;
        } catch (SQLException error) {
            throw new IllegalStateException("读取本地数据库失败", error);
        }
    }

    synchronized <T> T write(Function<Session, T> operation) {
        try (Connection db = open()) {
            db.setAutoCommit(false);
            try {
                T result = operation.apply(new Session(db));
                db.commit();
                return result;
            } catch (RuntimeException error) {
                db.rollback();
                throw error;
            }
        } catch (SQLException error) {
            throw new IllegalStateException("写入本地数据库失败", error);
        }
    }

    private Connection open() throws SQLException {
        Connection db = DriverManager.getConnection(url);
        try (var statement = db.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 5000");
        }
        return db;
    }

    final class Session {
        private final Connection db;

        private Session(Connection db) {
            this.db = db;
        }

        <T> Optional<T> find(Table table, String id, Class<T> type) {
            return select(table, " WHERE id = ?", id, type).stream().findFirst();
        }

        <T> List<T> byOwner(Table table, String owner, Class<T> type) {
            return select(table, " WHERE owner_key = ?", owner, type);
        }

        <T> List<T> all(Table table, Class<T> type) {
            return select(table, "", null, type);
        }

        private <T> List<T> select(Table table, String where, String parameter, Class<T> type) {
            try (var query = db.prepareStatement("SELECT document FROM " + table + where + " ORDER BY rowid DESC")) {
                if (parameter != null) {
                    query.setString(1, parameter);
                }
                try (var rows = query.executeQuery()) {
                    List<T> results = new ArrayList<>();
                    while (rows.next()) {
                        results.add(json.readValue(rows.getString(1), type));
                    }
                    return results;
                }
            } catch (SQLException | IOException error) {
                throw new IllegalStateException("加载数据失败", error);
            }
        }

        void put(Table table, String id, String owner, Object value) {
            try (var statement = db.prepareStatement(
                    "INSERT INTO " + table + "(id, owner_key, document) VALUES (?, ?, ?) " +
                    "ON CONFLICT(id) DO UPDATE SET owner_key=excluded.owner_key, document=excluded.document")) {
                statement.setString(1, id);
                statement.setString(2, owner);
                statement.setString(3, json.writeValueAsString(value));
                statement.executeUpdate();
            } catch (SQLException | IOException error) {
                throw new IllegalStateException("保存数据失败", error);
            }
        }

        void delete(Table table, String id) {
            try (var statement = db.prepareStatement("DELETE FROM " + table + " WHERE id=?")) {
                statement.setString(1, id);
                statement.executeUpdate();
            } catch (SQLException error) {
                throw new IllegalStateException("删除数据失败", error);
            }
        }
    }
}
