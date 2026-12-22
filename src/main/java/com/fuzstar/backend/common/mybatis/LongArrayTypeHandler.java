package com.fuzstar.backend.common.mybatis;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * MyBatis TypeHandler mapping PostgreSQL BIGINT[] to List<Long>.
 */
public class LongArrayTypeHandler extends BaseTypeHandler<List<Long>> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, List<Long> parameter, JdbcType jdbcType) throws SQLException {
        Connection conn = ps.getConnection();
        Long[] arr = parameter.toArray(new Long[0]);
        Array sqlArray = conn.createArrayOf("bigint", arr);
        ps.setArray(i, sqlArray);
    }

    @Override
    public List<Long> getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return toList(rs.getArray(columnName));
    }

    @Override
    public List<Long> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return toList(rs.getArray(columnIndex));
    }

    @Override
    public List<Long> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return toList(cs.getArray(columnIndex));
    }

    private List<Long> toList(Array sqlArray) throws SQLException {
        if (sqlArray == null) {
            return List.of();
        }
        Object raw = sqlArray.getArray();
        if (raw instanceof Long[] longs) {
            return new ArrayList<>(Arrays.asList(longs));
        }
        if (raw instanceof Object[] objs) {
            List<Long> res = new ArrayList<>(objs.length);
            for (Object o : objs) {
                if (o instanceof Number n) {
                    res.add(n.longValue());
                } else if (o != null) {
                    res.add(Long.parseLong(o.toString()));
                }
            }
            return res;
        }
        return List.of();
    }
}
