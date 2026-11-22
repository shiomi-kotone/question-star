package com.wenqu;

import java.util.TimeZone;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan(basePackages = "com.wenqu", annotationClass = org.apache.ibatis.annotations.Mapper.class)
public class WenquApplication {

    private static final String SOCKET_DIR_PROPERTY = "jdk.net.unixdomain.tmpdir";
    /** 和数据库会话时区（+08:00）、JDBC 的 serverTimezone=Asia/Shanghai 一致。 */
    static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";

    public static void main(String[] args) {
        useSystemTempForLocalSockets();
        useDatabaseTimeZone();
        SpringApplication.run(WenquApplication.class, args);
    }

    /**
     * 数据库里的时间是不带时区的本地时间，有的由数据库默认值写入（数据库时区 +08:00），
     * 有的由程序 LocalDateTime.now() 写入（JVM 时区）。开发机的系统时区是 -08:00 时，两者差 16 小时：
     * 提交时间早于开始时间，起止时间换算错位，回收趋势把晚上的提交算到前一天。
     * 所以启动时把 JVM 默认时区设成和数据库一致；环境变量 WENQU_TIME_ZONE 可以改，但必须和数据库会话时区相同。
     * 测试在 pom.xml 的 surefire argLine 里用 -Duser.timezone 设成同一个值。
     */
    static void useDatabaseTimeZone() {
        String zone = System.getenv().getOrDefault("WENQU_TIME_ZONE", DEFAULT_TIME_ZONE);
        TimeZone.setDefault(TimeZone.getTimeZone(java.time.ZoneId.of(zone)));
    }

    /**
     * 在开发机上，JDK 无法在用户 Temp 目录创建本地套接字，Tomcat 会因此启动失败，
     * 报错是 “Unable to establish loopback connection”。
     * 系统 Temp 目录没有这个问题。必须在第一次使用 NIO 之前设置，SystemRoot 只在 Windows 上存在。
     */
    private static void useSystemTempForLocalSockets() {
        String systemRoot = System.getenv("SystemRoot");
        if (systemRoot != null && System.getProperty(SOCKET_DIR_PROPERTY) == null) {
            System.setProperty(SOCKET_DIR_PROPERTY, systemRoot + "\\Temp");
        }
    }
}
