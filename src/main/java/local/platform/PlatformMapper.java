package local.platform;

import org.apache.ibatis.annotations.*;
import java.util.List;
import static local.platform.PlatformStore.Table;

/** Only the closed Table enum is substituted. All request values are bound parameters. */
interface PlatformMapper {
    @Select("SELECT document FROM ${table} WHERE id=#{id}")
    String find(@Param("table") Table table, @Param("id") String id);

    @Select("SELECT document FROM ${table} WHERE owner_key=#{owner} ORDER BY rowid DESC")
    List<String> byOwner(@Param("table") Table table, @Param("owner") String owner);

    @Select("SELECT document FROM ${table} ORDER BY rowid DESC")
    List<String> all(@Param("table") Table table);

    @Insert("INSERT INTO ${table}(id,owner_key,document) VALUES(#{id},#{owner},#{document}) " +
            "ON CONFLICT(id) DO UPDATE SET owner_key=excluded.owner_key,document=excluded.document")
    void put(@Param("table") Table table, @Param("id") String id,
             @Param("owner") String owner, @Param("document") String document);

    @Delete("DELETE FROM ${table} WHERE id=#{id}")
    void delete(@Param("table") Table table, @Param("id") String id);
}
