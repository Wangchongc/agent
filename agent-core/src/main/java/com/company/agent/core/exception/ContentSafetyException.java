/**
 * @author jack
 */
package com.company.agent.core.exception;

public class ContentSafetyException extends RuntimeException {

    public ContentSafetyException(String reason) {
        super(reason);
    }
}
