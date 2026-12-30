package com.devarena.studyroom;

import org.springframework.http.HttpStatus;

/** 协议只向平台返回业务错误码。 */
final class BookingException extends RuntimeException {

    final HttpStatus status;

    BookingException(HttpStatus status, String code) {
        super(code);
        this.status = status;
    }

    static BookingException invalidRequest() {
        return new BookingException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
    }
}
