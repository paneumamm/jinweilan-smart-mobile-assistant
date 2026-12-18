package com.jinweilan.trade.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class Conflict {
    public static void require(boolean condition, String message) {
        if (!condition) throw new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
