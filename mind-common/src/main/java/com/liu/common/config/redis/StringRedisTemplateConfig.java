package com.liu.common.config.redis;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.liu.common.aop.config.CacheContextHolder;
import com.liu.common.common.constant.RedisConstant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Random;

/**
 * 统一 Redis 配置（从 file-service 提到 common，供各业务模块复用）。
 * 只做两件事：暴露强序列化的 StringRedisTemplate；提供带随机 TTL / 空值缓存 / 命中埋点的缓存工具。
 */
@Slf4j
@Configuration
public class StringRedisTemplateConfig {

    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory factory) {
        StringRedisTemplate template = new StringRedisTemplate();
        template.setConnectionFactory(factory);

        // 强制指定 String 序列化（避免乱码）
        template.setKeySerializer(new StringRedisSerializer());
        template.setValueSerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());
        template.setHashValueSerializer(new StringRedisSerializer());

        template.setEnableTransactionSupport(false);
        template.afterPropertiesSet();
        return template;
    }

    @Bean
    public RedisCacheUtils redisCacheUtils(StringRedisTemplate stringRedisTemplate) {
        return new RedisCacheUtils(stringRedisTemplate);
    }

    public static class RedisCacheUtils {

        private final StringRedisTemplate stringRedisTemplate;

        private final Random random = new Random();

        public RedisCacheUtils(StringRedisTemplate stringRedisTemplate) {
            this.stringRedisTemplate = stringRedisTemplate;
        }

        /**
         * 基础过期时间 + 0~10 分钟随机值，避免同一时刻批量失效造成缓存雪崩
         */
        public <T> void setWithRandomExpire(String key, T obj, long baseExpireSeconds) {
            if (obj == null) {
                throw new RuntimeException("缓存对象不能为空：" + key);
            }
            String json = JSONUtil.toJsonStr(obj);
            long randomExpire = baseExpireSeconds + random.nextInt(10 * 60);
            stringRedisTemplate.opsForValue().set(key, json, randomExpire);
        }

        /**
         * 不过期写入，用于统计类缓存（数量等）
         */
        public <T> void setWithKeep(String key, T obj) {
            if (obj == null) {
                throw new RuntimeException("缓存对象不能为空：" + key);
            }
            stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(obj));
        }

        public <T> T get(String key, Class<T> clazz) {
            try {
                String json = stringRedisTemplate.opsForValue().get(key);

                if (!StrUtil.isBlank(json) && !RedisConstant.CACHE_NULL_OBJECT.equals(json)) {
                    CacheContextHolder.setCacheHit(true);
                    CacheContextHolder.setCacheNull(false);
                    return JSONUtil.toBean(json, clazz);
                }
                if (RedisConstant.CACHE_NULL_OBJECT.equals(json)) {
                    CacheContextHolder.setCacheHit(true);
                    CacheContextHolder.setCacheNull(true);
                } else {
                    CacheContextHolder.setCacheHit(false);
                }
                return null;
            } catch (Exception e) {
                if (e instanceof RedisConnectionFailureException
                        || e instanceof SerializationException
                        || e instanceof RedisSystemException) {
                    CacheContextHolder.setCacheHit(false);
                    CacheContextHolder.setCacheNull(false);
                    CacheContextHolder.setCacheException(true);
                    log.error("Redis GET操作异常，key={}", key, e);
                    return null;
                }
            }
            return null;
        }

        public <T> T get(String key, Type type) {
            try {
                String json = stringRedisTemplate.opsForValue().get(key);

                if (!StrUtil.isBlank(json) && !RedisConstant.CACHE_NULL_OBJECT.equals(json)) {
                    CacheContextHolder.setCacheHit(true);
                    CacheContextHolder.setCacheNull(false);
                    return JSONUtil.toBean(json, type, false);
                }
                if (RedisConstant.CACHE_NULL_OBJECT.equals(json)) {
                    CacheContextHolder.setCacheHit(true);
                    CacheContextHolder.setCacheNull(true);
                } else {
                    CacheContextHolder.setCacheHit(false);
                }
                return null;
            } catch (Exception e) {
                if (e instanceof RedisConnectionFailureException
                        || e instanceof SerializationException
                        || e instanceof RedisSystemException) {
                    CacheContextHolder.setCacheHit(false);
                    CacheContextHolder.setCacheNull(false);
                    CacheContextHolder.setCacheException(true);
                    log.error("Redis GET操作异常，key={}", key, e);
                    return null;
                }
            }
            return null;
        }

        public void setEmptyValue(String key, long expireSeconds) {
            stringRedisTemplate.opsForValue().set(key, RedisConstant.CACHE_NULL_OBJECT, expireSeconds);
        }

        public boolean exists(String key) {
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key));
        }

        public void delete(String key) {
            stringRedisTemplate.delete(key);
        }

        public void deleteBatch(Collection<String> keys) {
            stringRedisTemplate.delete(keys);
        }
    }
}
