package com.dbtool.core.diff;

import com.dbtool.core.model.ColumnMetadata;
import java.util.ArrayList;
import java.util.List;

public class DdlMigrationGenerator {
    public List<String> generateMigrationSql(TableDiff diff) {
        List<String> sqls = new ArrayList<>();
        String tbl = quoteIdentifier(diff.getTableName());
        for (ColumnDiff cDiff : diff.getColumnDiffs()) {
            String colName = quoteIdentifier(cDiff.getColumnName());
            if (cDiff.getType() == DifferenceType.ADDED) {
                ColumnMetadata col = cDiff.getTargetColumn();
                String def = "ALTER TABLE " + tbl + " ADD COLUMN " + colName + " " + col.getTypeName();
                if (!col.isNullable()) def += " NOT NULL";
                sqls.add(def + ";");
            } else if (cDiff.getType() == DifferenceType.REMOVED) {
                sqls.add("ALTER TABLE " + tbl + " DROP COLUMN " + colName + ";");
            }
        }
        return sqls;
    }

    private static String quoteIdentifier(String id) {
        if (id == null) return "\"\"";
        if (id.matches("^[a-z_][a-z0-9_]*$") && !isSqlKeyword(id)) {
            return id;
        }
        return "\"" + id.replace("\"", "\"\"") + "\"";
    }

    private static boolean isSqlKeyword(String s) {
        switch (s.toLowerCase()) {
            case "select": case "from": case "where": case "table": case "user":
            case "order": case "group": case "index": case "key": case "values":
            case "insert": case "update": case "delete": case "create": case "drop":
            case "alter": case "column": case "constraint": case "default": case "check":
                return true;
            default:
                return false;
        }
    }
}
