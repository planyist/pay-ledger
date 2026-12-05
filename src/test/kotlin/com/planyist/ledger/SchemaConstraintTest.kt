package com.planyist.ledger

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional

@SpringBootTest
@Import(TestcontainersConfiguration::class)
@Transactional
class SchemaConstraintTest @Autowired constructor(
    private val jdbc: JdbcClient,
) {

    @Test
    fun `시스템 계정이 시드되어 있다`() {
        val codes = jdbc.sql("SELECT system_code FROM account WHERE account_type = 'SYSTEM'")
            .query(String::class.java)
            .list()

        assertThat(codes).containsExactlyInAnyOrder("CUSTODY", "FEE_REVENUE")
    }

    @Test
    fun `고객 계정은 가용 잔액이 음수가 될 수 없다`() {
        val customer = createAccount("CUSTOMER", ownerId = 1)

        assertThatThrownBy {
            jdbc.sql("UPDATE account SET posted_balance = -1 WHERE id = :id")
                .param("id", customer)
                .update()
        }.isInstanceOf(DataIntegrityViolationException::class.java)
    }

    @Test
    fun `시스템 계정은 음수 잔액을 허용한다`() {
        val custody = systemAccount("CUSTODY")

        val updated = jdbc.sql("UPDATE account SET posted_balance = -5100 WHERE id = :id")
            .param("id", custody)
            .update()

        assertThat(updated).isEqualTo(1)
    }

    @Test
    fun `이체 기록은 수정할 수 없다`() {
        val customer = createAccount("CUSTOMER", ownerId = 1)
        val transferId = insertTransfer(
            type = "CHARGE",
            from = systemAccount("CUSTODY"),
            to = customer,
            amount = 10_000,
            externalRef = "bank-tx-1",
        )

        assertThatThrownBy {
            jdbc.sql("UPDATE transfer SET amount = 1 WHERE id = :id")
                .param("id", transferId)
                .update()
        }.isInstanceOf(DataAccessException::class.java)
            .hasMessageContaining("append-only")
    }

    @Test
    fun `계정과 통화가 다른 이체는 거부된다`() {
        val krwAccount = createAccount("CUSTOMER", ownerId = 1, currency = "KRW")
        val usdAccount = createAccount("CUSTOMER", ownerId = 2, currency = "USD")

        assertThatThrownBy {
            insertTransfer(type = "P2P", from = krwAccount, to = usdAccount, amount = 100)
        }.isInstanceOf(DataIntegrityViolationException::class.java)
    }

    @Test
    fun `같은 가맹점 주문번호의 결제는 한 번만 기록된다`() {
        val customer = createAccount("CUSTOMER", ownerId = 1)
        val merchant = createAccount("MERCHANT", ownerId = 100)
        insertTransfer(type = "PAYMENT", from = customer, to = merchant, amount = 5_000, externalRef = "order-123")

        assertThatThrownBy {
            insertTransfer(type = "PAYMENT", from = customer, to = merchant, amount = 5_000, externalRef = "order-123")
        }.isInstanceOf(DuplicateKeyException::class.java)
    }

    @Test
    fun `같은 거래는 두 번 취소할 수 없다`() {
        val customer = createAccount("CUSTOMER", ownerId = 1)
        val merchant = createAccount("MERCHANT", ownerId = 100)
        val payment = insertTransfer(type = "PAYMENT", from = customer, to = merchant, amount = 3_000, externalRef = "order-1")
        insertTransfer(type = "REVERSAL", from = merchant, to = customer, amount = 3_000, reversalOf = payment)

        assertThatThrownBy {
            insertTransfer(type = "REVERSAL", from = merchant, to = customer, amount = 3_000, reversalOf = payment)
        }.isInstanceOf(DuplicateKeyException::class.java)
    }

    @Test
    fun `같은 주체의 같은 멱등성 키는 한 번만 저장된다`() {
        insertIdempotencyKey(principalType = "CUSTOMER", principalId = 1, key = "key-1")

        assertThatThrownBy {
            insertIdempotencyKey(principalType = "CUSTOMER", principalId = 1, key = "key-1")
        }.isInstanceOf(DuplicateKeyException::class.java)
    }

    @Test
    fun `다른 주체는 같은 멱등성 키를 쓸 수 있다`() {
        insertIdempotencyKey(principalType = "CUSTOMER", principalId = 1, key = "key-1")
        insertIdempotencyKey(principalType = "CUSTOMER", principalId = 2, key = "key-1")

        val count = jdbc.sql("SELECT count(*) FROM idempotency_key WHERE idem_key = 'key-1'")
            .query(Long::class.java)
            .single()

        assertThat(count).isEqualTo(2)
    }

    private fun createAccount(type: String, ownerId: Long, currency: String = "KRW"): Long =
        jdbc.sql(
            """
            INSERT INTO account (account_type, owner_id, currency)
            VALUES (:type, :ownerId, :currency)
            RETURNING id
            """
        )
            .param("type", type)
            .param("ownerId", ownerId)
            .param("currency", currency)
            .query(Long::class.java)
            .single()

    private fun systemAccount(code: String, currency: String = "KRW"): Long =
        jdbc.sql("SELECT id FROM account WHERE system_code = :code AND currency = :currency")
            .param("code", code)
            .param("currency", currency)
            .query(Long::class.java)
            .single()

    private fun insertTransfer(
        type: String,
        from: Long,
        to: Long,
        amount: Long,
        currency: String = "KRW",
        externalRef: String? = null,
        reversalOf: Long? = null,
    ): Long =
        jdbc.sql(
            """
            INSERT INTO transfer
                (group_id, transfer_type, from_account_id, to_account_id,
                 amount, currency, external_ref, reversal_of_id)
            VALUES
                (gen_random_uuid(), :type, :from, :to,
                 :amount, :currency, :externalRef, :reversalOf)
            RETURNING id
            """
        )
            .param("type", type)
            .param("from", from)
            .param("to", to)
            .param("amount", amount)
            .param("currency", currency)
            .param("externalRef", externalRef)
            .param("reversalOf", reversalOf)
            .query(Long::class.java)
            .single()

    private fun insertIdempotencyKey(principalType: String, principalId: Long, key: String) {
        jdbc.sql(
            """
            INSERT INTO idempotency_key
                (principal_type, principal_id, idem_key, request_hash, status)
            VALUES
                (:principalType, :principalId, :key, :hash, 'IN_PROGRESS')
            """
        )
            .param("principalType", principalType)
            .param("principalId", principalId)
            .param("key", key)
            .param("hash", "0".repeat(64))
            .update()
    }
}