package com.example.hotelbooking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import lombok.Getter;
import lombok.Setter;

@Configuration
@ConfigurationProperties(prefix = "minio")
@Getter
@Setter
public class MinioProperties {

    private String endpoint = "http://localhost:9000";
    private String publicUrl = "http://localhost:9000";
    private String accessKey = "";
    private String secretKey = "";
    private Bucket bucket = new Bucket();

    @Getter
    @Setter
    public static class Bucket {
        private String avatars = "hotel-avatars";
        private String accommodations = "hotel-accommodations";
        private String publicBucket = "hotel-public";

        public String getPublic() {
            return publicBucket;
        }

        public void setPublic(String publicBucket) {
            this.publicBucket = publicBucket;
        }
    }
}
