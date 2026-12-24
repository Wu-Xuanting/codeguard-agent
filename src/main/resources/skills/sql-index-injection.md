---
id: sql-index-injection
name: SQL Injection & Query Performance Review
priority: 95
fileExtensions: .java,.xml,.sql,.kt
keywords: SELECT,UPDATE,DELETE,INSERT,${,createNativeQuery,JdbcTemplate,PreparedStatement,@Query,Mapper,ORDER BY,LIKE
summary: 检查 SQL 字符串拼接注入、MyBatis ${} 风险、索引失效与循环内 N+1 查询
---
# SQL 安全与查询性能审查清单

1. **SQL 注入风险**：
   - 检查字符串拼接构造 SQL（如 `"SELECT ... WHERE id = " + id`）或 MyBatis XML 中误用 `${param}` 替代 `#{param}`；
   - 动态排序字段（`ORDER BY`）若必须拼接，是否做了严格白名单校验。
2. **索引失效与全表扫描**：
   - `WHERE` 条件中对索引列做函数计算、隐式类型转换或前导通配符 `LIKE '%xxx'`；
   - `UPDATE` / `DELETE` 语句是否遗漏 `WHERE` 条件或缺少分页/批量上限。
3. **N+1 查询与大事务**：
   - 检查 `for` 循环内部直接调用 DAO/Mapper 查询数据库（应改为 `IN` 批量查询）；
   - 检查单次 `IN (...)` 列表是否无上限。
