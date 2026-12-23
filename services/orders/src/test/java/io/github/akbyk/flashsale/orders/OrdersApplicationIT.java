package io.github.akbyk.flashsale.orders;

import io.github.akbyk.flashsale.platform.testsupport.PostgresTestConfiguration;
import io.github.akbyk.flashsale.platform.testsupport.ServiceSmokeTest;
import org.springframework.context.annotation.Import;

@Import(PostgresTestConfiguration.class)
class OrdersApplicationIT extends ServiceSmokeTest {}
