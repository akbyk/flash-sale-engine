package io.github.akbyk.flashsale.waitingroom;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import io.github.akbyk.flashsale.platform.testsupport.ServiceSmokeTest;
import org.springframework.context.annotation.Import;

@Import(RedisTestConfiguration.class)
class WaitingRoomApplicationIT extends ServiceSmokeTest {}
