package io.github.lanxuan.lan.store;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("admin")
@MapperScan("io.github.lanxuan.lan.store.dao")
class StorePersistence {
}
