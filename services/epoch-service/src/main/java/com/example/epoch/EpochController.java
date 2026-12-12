package com.example.epoch;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** HTTP entry point: the path comes from {@code epoch.endpoint-path}; only JSON is accepted. */
@RestController
class EpochController {

    @PostMapping(path = "${epoch.endpoint-path}", consumes = MediaType.APPLICATION_JSON_VALUE)
    EpochResponse toEpoch(@RequestBody EpochRequest request) {
        return new EpochResponse(EpochConverter.toEpochSeconds(request.date()));
    }
}
