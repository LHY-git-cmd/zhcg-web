package local.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import org.sqlite.SQLiteDataSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

@Repository
class PlatformStore {
    enum Table { SERVICE, SPACE, RESOURCE, MEMBER, EVENT, ATTACHMENT, VISIT, FACILITY, PROVIDER_GRANTS }
    private final SqlSessionFactory sessions;
    private final ObjectMapper json;

    PlatformStore(ObjectMapper json, @Value("${platform.data-path}") String dataPath)
            throws IOException, SQLException {
        this.json = json;
        Path path = Path.of(dataPath).toAbsolutePath().normalize();
        Files.createDirectories(path.getParent());
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + path + "?busy_timeout=5000");
        Configuration config = new Configuration(new Environment("local", new JdbcTransactionFactory(), source));
        config.addMapper(PlatformMapper.class);
        sessions = new SqlSessionFactoryBuilder().build(config);
        try (var db = source.getConnection(); var statement = db.createStatement()) {
            for (Table table : Table.values()) {
                statement.execute("CREATE TABLE IF NOT EXISTS " + table +
                        " (id TEXT PRIMARY KEY, owner_key TEXT NOT NULL, document TEXT NOT NULL)");
                statement.execute("CREATE INDEX IF NOT EXISTS idx_" + table + "_owner ON " + table + "(owner_key)");
            }
        }
    }

    <T> T read(Function<Session, T> operation) {
        try (SqlSession sql = sessions.openSession(false)) {
            T value = operation.apply(new Session(sql.getMapper(PlatformMapper.class)));
            sql.commit();
            return value;
        }
    }

    // A single JAR serializes the check-and-create sequence. Closing an uncommitted session rolls it back.
    synchronized <T> T write(Function<Session, T> operation) {
        return read(operation);
    }

    final class Session {
        private final PlatformMapper mapper;
        private Session(PlatformMapper mapper) { this.mapper = mapper; }

        <T> Optional<T> find(Table table, String id, Class<T> type) {
            return Optional.ofNullable(mapper.find(table, id)).map(row -> decode(row, type));
        }

        <T> List<T> byOwner(Table table, String owner, Class<T> type) {
            return new ArrayList<>(mapper.byOwner(table, owner).stream().map(row -> decode(row, type)).toList());
        }

        <T> List<T> all(Table table, Class<T> type) {
            return mapper.all(table).stream().map(row -> decode(row, type)).toList();
        }

        private <T> T decode(String row, Class<T> type) {
            try {
                return json.readValue(row, type);
            } catch (IOException error) {
                throw new IllegalStateException("加载数据失败", error);
            }
        }

        void put(Table table, String id, String owner, Object value) {
            try {
                mapper.put(table, id, owner, json.writeValueAsString(value));
            } catch (IOException error) {
                throw new IllegalStateException("保存数据失败", error);
            }
        }

        void delete(Table table, String id) { mapper.delete(table, id); }
    }
}
