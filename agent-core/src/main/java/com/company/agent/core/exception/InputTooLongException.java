/**
 * @author jack
 */
package com.company.agent.core.exception;

public class InputTooLongException extends RuntimeException {

    public InputTooLongException(int actualLength, int maxLength) {
        super("输入长度 " + actualLength + " 超过限制 " + maxLength);
    }
}
