package com.iapc.retrieval.post.candidates;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.iapc.retrieval.post.config.PostProperties;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import java.net.URI;
import java.util.List;

/** Calls GET http://retrieval-pre/api/search (Story 3: normalization + filters + vector search). */
@Component
public class RetrievalPreClient implements CandidateSource {

    private final RestClient client;

    public RetrievalPreClient(@LoadBalanced RestClient.Builder loadBalanced, PostProperties props) {
        this.client = loadBalanced.baseUrl(props.getRetrievalPreUrl()).build();
    }

    @Override
    public Candidates search(String query, int k, List<String> filters) {
        Response r = client.get().uri(b -> uri(b, query, k, filters)).retrieve().body(Response.class);
        if (r == null) {
            throw new IllegalStateException("retrieval-pre returned an empty answer");
        }
        return new Candidates(r.query(), r.hits() == null ? List.of() : r.hits());
    }

    private static URI uri(UriBuilder b, String query, int k, List<String> filters) {
        b.path("/api/search").queryParam("q", "{q}").queryParam("k", k);
        List<String> f = filters == null ? List.of() : filters;
        for (int i = 0; i < f.size(); i++) {
            b.queryParam("filter", "{f" + i + "}");
        }
        // values go in as URI variables, so they are encoded (| , : and spaces in filters and questions)
        Object[] values = new Object[f.size() + 1];
        values[0] = query;
        for (int i = 0; i < f.size(); i++) {
            values[i + 1] = f.get(i);
        }
        return b.build(values);
    }

    /** Only the fields we need from retrieval-pre's answer. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(String query, List<Candidate> hits) {
    }
}
