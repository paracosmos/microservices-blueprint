package com.matoo.user.adapter.`in`.event.amqp

import com.matoo.core.event.RejectedEventException
import com.matoo.core.event.TopicHandler
import com.matoo.core.event.amqp.AmqpTopology
import com.matoo.user.adapter.`in`.event.UserEventDispatcher
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.amqp.core.AcknowledgeMode
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.FanoutExchange
import org.springframework.amqp.core.Message
import org.springframework.amqp.core.MessageProperties
import org.springframework.amqp.core.Queue
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitAdmin
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer
import java.net.URI
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The listener's ack, retry and dead-letter paths. The broker tests run only when TEST_AMQP_URL is
 * set, like the Rust ones; TEST_AMQP_QUEUE_TYPE=classic for LavinMQ.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserAmqpEventListenerTest {
    private var factory: CachingConnectionFactory? = null
    private lateinit var admin: RabbitAdmin
    private lateinit var template: RabbitTemplate
    private val queueType = System.getenv("TEST_AMQP_QUEUE_TYPE") ?: AmqpTopology.QUORUM
    private val stream = "test.events.${UUID.randomUUID()}"
    private val group = "test-group"
    private val handled = CopyOnWriteArrayList<String>()
    private var container: SimpleMessageListenerContainer? = null

    @BeforeAll
    fun connect() {
        val url = System.getenv("TEST_AMQP_URL") ?: return
        val cf =
            CachingConnectionFactory(URI(url)).apply {
                setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED)
                setPublisherReturns(true)
            }
        factory = cf
        admin = RabbitAdmin(cf)
        template = RabbitTemplate(cf).apply { setMandatory(true) }
        val exchange = TopicExchange(stream, true, false)
        val dlx = FanoutExchange(AmqpTopology.deadLetterExchange(stream), true, false)
        val dlq = Queue(AmqpTopology.deadLetterQueue(stream), true, false, false, AmqpTopology.typeArguments(queueType))
        val main = Queue(AmqpTopology.queue(stream, group), true, false, false, AmqpTopology.groupQueueArguments(stream, queueType))
        val retry =
            Queue(
                AmqpTopology.retryQueue(stream, group),
                true,
                false,
                false,
                AmqpTopology.retryQueueArguments(stream, group, queueType),
            )
        listOf(exchange, dlx).forEach(admin::declareExchange)
        listOf(dlq, main, retry).forEach(admin::declareQueue)
        admin.declareBinding(BindingBuilder.bind(dlq).to(dlx))
        admin.declareBinding(BindingBuilder.bind(main).to(exchange).with("#"))
    }

    @AfterEach
    fun stop() {
        container?.stop()
        container = null
        handled.clear()
    }

    @AfterAll
    fun close() {
        val cf = factory ?: return
        admin.deleteQueue(AmqpTopology.queue(stream, group))
        admin.deleteQueue(AmqpTopology.retryQueue(stream, group))
        admin.deleteQueue(AmqpTopology.deadLetterQueue(stream))
        admin.deleteExchange(stream)
        admin.deleteExchange(AmqpTopology.deadLetterExchange(stream))
        cf.destroy()
    }

    private fun handler(
        type: String,
        result: () -> Boolean,
    ) = object : TopicHandler {
        override val topic = type

        override suspend fun handleJson(json: String): Boolean {
            handled.add(json)
            return result()
        }
    }

    private fun start(vararg handlers: TopicHandler) {
        assumeTrue(factory != null, "TEST_AMQP_URL not set")
        container =
            SimpleMessageListenerContainer(factory!!).apply {
                setQueueNames(AmqpTopology.queue(stream, group))
                acknowledgeMode = AcknowledgeMode.MANUAL
                setMessageListener(
                    UserAmqpEventListener(UserEventDispatcher(handlers.toList()), template, AmqpTopology.retryQueue(stream, group)),
                )
                start()
            }
    }

    private fun publish(
        type: String,
        body: String = """{"eventId":"${UUID.randomUUID()}","eventType":"$type","payload":{}}""",
        retries: Int? = null,
    ) {
        val props =
            MessageProperties().apply {
                contentType = MessageProperties.CONTENT_TYPE_JSON
                retries?.let { setHeader(AmqpTopology.RETRY_COUNT_HEADER, it) }
            }
        template.send(stream, type, Message(body.toByteArray(), props))
    }

    private fun waitFor(queue: String): Message? {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            template.receive(queue)?.let { return it }
            Thread.sleep(POLL_MS)
        }
        return null
    }

    @Test
    fun `retryCount reads any integer width`() {
        assertEquals(0, UserAmqpEventListener.retryCount(null))
        assertEquals(0, UserAmqpEventListener.retryCount("3"))
        assertEquals(0, UserAmqpEventListener.retryCount(-1))
        assertEquals(3, UserAmqpEventListener.retryCount(3.toByte()))
        assertEquals(3, UserAmqpEventListener.retryCount(3.toShort()))
        assertEquals(3, UserAmqpEventListener.retryCount(3))
        assertEquals(3, UserAmqpEventListener.retryCount(3L))
    }

    @Test
    fun `a handled event is acked`() {
        start(handler("test.ok") { true })
        publish("test.ok")
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (handled.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        assertEquals(1, handled.size)
        container?.stop()
        assertNull(template.receive(AmqpTopology.queue(stream, group)))
        assertNull(template.receive(AmqpTopology.retryQueue(stream, group)))
        assertNull(template.receive(AmqpTopology.deadLetterQueue(stream)))
    }

    @Test
    fun `a failed event is copied to the retry queue with its count`() {
        start(handler("test.fail") { false })
        publish("test.fail")
        val retried = assertNotNull(waitFor(AmqpTopology.retryQueue(stream, group)))
        assertEquals(1, UserAmqpEventListener.retryCount(retried.messageProperties.headers[AmqpTopology.RETRY_COUNT_HEADER]))
    }

    @Test
    fun `a rejected event goes to the dead-letter queue`() {
        start(handler("test.reject") { throw RejectedEventException("bad payload") })
        publish("test.reject")
        assertNotNull(waitFor(AmqpTopology.deadLetterQueue(stream)))
    }

    @Test
    fun `an event past the last delivery goes to the dead-letter queue`() {
        start(handler("test.fail") { false })
        publish("test.fail", retries = AmqpTopology.MAX_DELIVERIES - 1)
        assertNotNull(waitFor(AmqpTopology.deadLetterQueue(stream)))
        assertNull(template.receive(AmqpTopology.retryQueue(stream, group)))
    }

    @Test
    fun `an undecodable message is rejected`() {
        start()
        publish("test.junk", "not json")
        assertNotNull(waitFor(AmqpTopology.deadLetterQueue(stream)))
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L
    }
}
