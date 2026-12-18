package com.dbtool.core.diff;

import com.dbtool.core.dialect.DatabaseDialect;
import java.util.ArrayList;
import java.util.List;

public class DataSyncSqlGenerator {
    private final DatabaseDialect dialect;

    public DataSyncSqlGenerator(DatabaseDialect dialect) {
        this.dialect = dialect;
    }

    public List<String> generateSyncSql(DataDiffResult diff) {
        List<String> statements = new ArrayList<>();
        String tbl = dialect.quoteIdentifier(diff.getTableName());
        String idCol = dialect.quoteIdentifier("id");
        for (RowDiff r : diff.getRowDiffs()) {
            if (r.getType() == DifferenceType.REMOVED) {
                Object pkObj = r.getPrimaryKey();
                String pkLiteral;
                if (pkObj == null) {
                    pkLiteral = "NULL";
                } else if (pkObj instanceof Number || pkObj instanceof Boolean) {
                    pkLiteral = pkObj.toString();
                } else {
                    String pkStr = pkObj.toString();
                    pkLiteral = pkStr.matches("-?\\d+(\\.\\d+)?")
                            ? pkStr
                            : "'" + pkStr.replace("'", "''") + "'";
                }
                statements.add("DELETE FROM " + tbl + " WHERE " + idCol + " = " + pkLiteral + ";");
            }
        }
        return statements;
    }
}
