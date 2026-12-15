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

package org.camelbee.config;

import jakarta.annotation.PostConstruct;
import org.apache.camel.CamelContext;
import org.camelbee.masking.Masker;
import org.camelbee.notifier.CamelBeeEventNotifier;
import org.camelbee.tracers.TracerService;
import org.camelbee.utils.ExchangeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/**
 * CamelBeeEventNotifierConfigurer.
 */
@Configuration
public class CamelBeeEventNotifierConfigurer {

  /**
   * The logger.
   */
  private static final Logger LOGGER = LoggerFactory.getLogger(CamelBeeEventNotifierConfigurer.class);

  @Autowired
  private CamelContext camelContext;

  @Autowired
  private TracerService tracerService;

  /*
   Masking defaults to ON, unlike every other camelbee switch, which default to off. The others fail
   closed by staying off; this one fails closed by staying on - forgetting to configure it must not
   be the thing that leaks a password into a traced body.
  */
  @Value("${camelbee.masking-enabled:true}")
  private boolean maskingEnabled;

  @Value("${camelbee.masked-keys:}")
  private String maskedKeys;

  @Value("${camelbee.tracer-body-enabled:true}")
  private boolean tracerBodyEnabled;

  /*
   Bounds how much of each body is kept, where tracer-max-messages-count only bounds how many
   messages are. Zero or less keeps bodies whole.
  */
  @Value("${camelbee.tracer-max-body-length:100000}")
  private int tracerMaxBodyLength;

  @Value("${camelbee.notifier-enabled:true}")
  private boolean notifierEnabled;

  /**
   * Creates EventNotifierSupport bean.
   */
  @PostConstruct
  public void onStart() {
    /*
     Applied before the notifier is attached, so nothing can be traced unmasked. ExchangeUtils also
     starts out masking with the default keys, so the window before this runs is safe rather than
     open - and stays safe if this configurer is never reached at all.
     */
    ExchangeUtils.configureMasking(
        maskingEnabled ? new Masker(true, Masker.parseKeys(maskedKeys)) : Masker.disabled(),
        tracerBodyEnabled,
        tracerMaxBodyLength);

    if (notifierEnabled) {
      // Only when notifier is enabled do we create the notifier
      // The notifiers themselves will check tracer-enabled and logging-enabled
      final CamelBeeEventNotifier camelBeeEventNotifier = new CamelBeeEventNotifier(tracerService);
      camelContext.getManagementStrategy().addEventNotifier(camelBeeEventNotifier);
    } else {
      LOGGER.debug("CamelBee event notifier disabled via camelbee.notifier-enabled=false");
    }
  }

}
