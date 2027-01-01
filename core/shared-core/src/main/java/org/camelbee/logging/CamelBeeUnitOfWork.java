/*
 * Copyright 2023 Rahmi Ege Karaosmanoglu
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.camelbee.logging;

import java.util.UUID;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.impl.engine.MDCUnitOfWork;
import org.camelbee.constants.CamelBeeConstants;
import org.camelbee.logging.model.RequestId;
import org.camelbee.logging.model.TransactionId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Specialized UnitOfWork for Camel exchanges that handles request and transaction IDs.
 * Manages the lifecycle of these IDs in the MDC context and exchange headers.
 */
public class CamelBeeUnitOfWork extends MDCUnitOfWork {

  private static final Logger logger = LoggerFactory.getLogger(CamelBeeUnitOfWork.class);

  /**
   * Creates a new CamelBeeUnitOfWork for the given exchange.
   * Initializes request and transaction IDs if this is the primary route.
   *
   * @param exchange the Camel exchange
   */
  public CamelBeeUnitOfWork(Exchange exchange) {
    // Camel reports the new exchange from within this call, so its ids have to be there before
    super(withIds(exchange), exchange.getContext().getInflightRepository(), "", false, false);

    if (shouldSkipProcessing(exchange)) {
      return;
    }

    initializeIds(exchange);
  }

  private boolean shouldSkipProcessing(Exchange exchange) {
    // Skip for sub-messages (enricher, multicast, etc.)
    if (exchange.getProperty(ExchangePropertyKey.CORRELATION_ID) != null) {
      logger.trace("Skipping ID processing for sub-message");
      return true;
    }

    // Skip if already processed
    if (exchange.getProperty(CamelBeeConstants.MDC_UNITOFWORK_EXECUTED) != null) {
      logger.trace("Skipping ID processing - already executed");
      return true;
    }

    exchange.setProperty(CamelBeeConstants.MDC_UNITOFWORK_EXECUTED, "executed");
    return false;
  }

  /** Only as properties: the first traced message shows the headers as they were received. */
  private static Exchange withIds(Exchange exchange) {
    if (exchange.getProperty(ExchangePropertyKey.CORRELATION_ID) != null
        || exchange.getProperty(CamelBeeConstants.MDC_UNITOFWORK_EXECUTED) != null) {
      return exchange;
    }
    final String caller = received(exchange, LoggingAttribute.REQUEST_ID);
    if (caller != null) {
      exchange.setProperty(CamelBeeConstants.CALLER_REQUEST_ID, caller);
    }
    exchange.setProperty(CamelBeeConstants.REQUEST_ID, UUID.randomUUID().toString());

    final String transactionId = received(exchange, LoggingAttribute.TRANSACTION_ID);
    exchange.setProperty(CamelBeeConstants.TRANSACTION_ID,
        transactionId != null ? transactionId : UUID.randomUUID().toString());
    return exchange;
  }

  private static String received(Exchange exchange, LoggingAttribute id) {
    return TransactionIds.clean(exchange.getMessage().getHeader(id.getAttributeName(), String.class));
  }

  private void initializeIds(Exchange exchange) {
    clearContext();
    initializeRequestId(exchange);
    initializeTransactionId(exchange);
  }

  private void clearContext() {
    RequestId.remove();
    TransactionId.remove();
    MdcContext.clearAll();
  }

  private void initializeRequestId(Exchange exchange) {
    final String requestId = exchange.getProperty(CamelBeeConstants.REQUEST_ID, String.class);
    RequestId.set(UUID.fromString(requestId));
    MdcContext.set(LoggingAttribute.REQUEST_ID, requestId);
    exchange.getMessage().setHeader(LoggingAttribute.REQUEST_ID.getAttributeName(), requestId);
    logger.trace("Initialized request ID: {}", requestId);
  }

  private void initializeTransactionId(Exchange exchange) {
    final String transactionId = exchange.getProperty(CamelBeeConstants.TRANSACTION_ID, String.class);
    TransactionId.set(transactionId);
    MdcContext.set(LoggingAttribute.TRANSACTION_ID, transactionId);

    if (received(exchange, LoggingAttribute.TRANSACTION_ID) == null) {
      exchange.getMessage().setHeader(LoggingAttribute.TRANSACTION_ID.getAttributeName(), transactionId);
    }

    logger.trace("Initialized transaction ID: {}", transactionId);
  }
}
