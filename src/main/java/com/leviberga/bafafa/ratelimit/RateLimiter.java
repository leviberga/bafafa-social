package com.leviberga.bafafa.ratelimit;

public interface RateLimiter {

    enum Action {
        AUTH_REGISTER("auth.register"), AUTH_LOGIN("auth.login"), DISCOVERY("discovery"),
        POST_CREATE("post.create"), POST_REPLY("post.reply"), POST_REPOST("post.repost"),
        GRAPH_FOLLOW("graph.follow"), ENGAGEMENT_LIKE("engagement.like");

        private final String metricValue;

        Action(String metricValue) {
            this.metricValue = metricValue;
        }

        public String metricValue() {
            return metricValue;
        }
    }

    void acquire(Action action, String key, RateLimitPolicy policy);
}