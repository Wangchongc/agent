/**
 * @author jack
 */
package com.company.agent.core.exception;

public class ModelNotFoundException extends RuntimeException {

    public ModelNotFoundException(String modelCode) {
        super("模型未找到: " + modelCode);
    }
}
