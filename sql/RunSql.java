import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;

/**
 * 极简 SQL 执行器（本机没装 mysql 命令行客户端时用）。
 * 用法：java -cp ".;mysql-connector-j-8.3.0.jar" RunSql <jdbcUrl> <user> <password> <sql文件或单条SQL>
 * 例：  java -cp ".;mysql-connector-j-8.3.0.jar" RunSql "jdbc:mysql://127.0.0.1:3306/gym?allowMultiQueries=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true" root 123456 upgrade_v9_training.sql
 */
public class RunSql {
    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.out.println("usage: RunSql <jdbcUrl> <user> <password> <file|sql>");
            return;
        }
        String content;
        boolean isFile;
        try {
            isFile = Files.exists(Paths.get(args[3]));
        } catch (java.nio.file.InvalidPathException e) {
            isFile = false; // 直接传的 SQL 里含 * 等字符，不可能是路径
        }
        if (isFile) {
            content = new String(Files.readAllBytes(Paths.get(args[3])), StandardCharsets.UTF_8);
        } else {
            content = args[3];
        }
        try (Connection c = DriverManager.getConnection(args[0], args[1], args[2]);
             Statement st = c.createStatement()) {
            boolean hasResult = st.execute(content);
            while (true) {
                if (hasResult) {
                    try (ResultSet rs = st.getResultSet()) {
                        ResultSetMetaData md = rs.getMetaData();
                        StringBuilder head = new StringBuilder();
                        for (int i = 1; i <= md.getColumnCount(); i++) {
                            if (i > 1) head.append(" | ");
                            head.append(md.getColumnLabel(i));
                        }
                        System.out.println(head);
                        while (rs.next()) {
                            StringBuilder row = new StringBuilder();
                            for (int i = 1; i <= md.getColumnCount(); i++) {
                                if (i > 1) row.append(" | ");
                                row.append(rs.getString(i));
                            }
                            System.out.println(row);
                        }
                    }
                } else {
                    int n = st.getUpdateCount();
                    if (n == -1) break;
                    System.out.println("updateCount = " + n);
                }
                hasResult = st.getMoreResults();
            }
            System.out.println("OK");
        }
    }
}