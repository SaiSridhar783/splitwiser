package com.splitwiseclone

import com.splitwiseclone.bridge.ActivityItem
import com.splitwiseclone.bridge.ActivityType
import com.splitwiseclone.bridge.AdjustmentSplitItem
import com.splitwiseclone.bridge.EngineResponse
import com.splitwiseclone.bridge.EngineThemeMode
import com.splitwiseclone.bridge.ExactSplitItem
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.ExportCsvRequest
import com.splitwiseclone.bridge.GroupInsightTotal
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.ItemizedLineItemInput
import com.splitwiseclone.bridge.ItemizedReceiptInput
import com.splitwiseclone.bridge.ListGroupsRequest
import com.splitwiseclone.bridge.ListSettlementsRequest
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.PercentSplitItem
import com.splitwiseclone.bridge.RecurrenceFrequency
import com.splitwiseclone.bridge.SearchExpensesRequest
import com.splitwiseclone.bridge.SharesSplitItem
import com.splitwiseclone.bridge.SplitInput
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.SplitwiseJson
import com.splitwiseclone.bridge.UpdateProfileRequest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineModelsSerializationTest {

    @Test
    fun engineResponse_decodesSuccessAndErrorEnvelopes() {
        val okJson = """{"ok":true,"data":{"version":"1.0.0","status":"ok"},"error":null}"""
        val okEnv = SplitwiseJson.decodeFromString(EngineResponse.serializer(), okJson)
        assertTrue(okEnv.ok)
        assertNotNull(okEnv.data)
        assertNull(okEnv.error)

        val errJson = """{"ok":false,"data":null,"error":{"code":"invalid_split","message":"Shares do not sum"}}"""
        val errEnv = SplitwiseJson.decodeFromString(EngineResponse.serializer(), errJson)
        assertFalse(errEnv.ok)
        assertNull(errEnv.data)
        assertEquals("invalid_split", errEnv.error?.code)
        assertEquals("Shares do not sum", errEnv.error?.message)
    }

    @Test
    fun splitInput_allSixVariantsUseModeDiscriminatorAndRoundTrip() {
        val variants = listOf(
            "equal" to SplitInput.Equal(listOf("u_self", "u_alex")),
            "exact" to SplitInput.Exact(listOf(ExactSplitItem("u_self", 600L), ExactSplitItem("u_alex", 400L))),
            "percent" to SplitInput.Percent(listOf(PercentSplitItem("u_self", 6000L), PercentSplitItem("u_alex", 4000L))),
            "shares" to SplitInput.Shares(listOf(SharesSplitItem("u_self", 2L), SharesSplitItem("u_alex", 1L))),
            "adjustment" to SplitInput.Adjustment(listOf(AdjustmentSplitItem("u_self", 200L), AdjustmentSplitItem("u_alex", 0L))),
            "itemized" to SplitInput.Itemized(
                ItemizedReceiptInput(
                    items = listOf(ItemizedLineItemInput("Pasta", 2400L, 1L, listOf("u_self", "u_alex"))),
                    taxMinor = 240L,
                    tipMinor = 360L,
                    discountMinor = 0L,
                ),
            ),
        )

        for ((expectedMode, input) in variants) {
            val encoded = SplitwiseJson.encodeToString(SplitInput.serializer(), input)
            val obj: JsonObject = SplitwiseJson.parseToJsonElement(encoded).jsonObject
            assertEquals(expectedMode, obj["mode"]?.jsonPrimitive?.content)
            val decoded = SplitwiseJson.decodeFromString(SplitInput.serializer(), encoded)
            assertEquals(input, decoded)
        }
    }

    @Test
    fun enums_matchContractSnakeCaseValues() {
        val groupTypes = GroupType.entries.map { SplitwiseJson.encodeToString(it).trim('"') }
        assertEquals(listOf("trip", "home", "couple", "other"), groupTypes)

        val splitModes = SplitMode.entries.map { SplitwiseJson.encodeToString(it).trim('"') }
        assertEquals(listOf("equal", "exact", "percent", "shares", "adjustment", "itemized"), splitModes)

        val categories = ExpenseCategory.entries.map { SplitwiseJson.encodeToString(it).trim('"') }
        assertEquals(18, categories.size)
        assertEquals(
            listOf(
                "general", "groceries", "dining", "rent", "utilities", "internet",
                "transportation", "fuel", "flight", "hotel", "entertainment", "movies",
                "shopping", "healthcare", "insurance", "gifts", "subscriptions", "education",
            ),
            categories,
        )

        val paymentMethods = PaymentMethod.entries.map { SplitwiseJson.encodeToString(it).trim('"') }
        assertEquals(
            listOf("cash", "upi", "venmo", "paypal", "bank_transfer", "card", "other"),
            paymentMethods,
        )

        val frequencies = RecurrenceFrequency.entries.map { SplitwiseJson.encodeToString(it).trim('"') }
        assertEquals(listOf("daily", "weekly", "biweekly", "monthly", "yearly"), frequencies)

        val themes = EngineThemeMode.entries.map { SplitwiseJson.encodeToString(it).trim('"') }
        assertEquals(listOf("system", "light", "dark"), themes)

        val activityTypes = ActivityType.entries.map { SplitwiseJson.encodeToString(it).trim('"') }
        assertEquals(23, activityTypes.size)
        assertTrue(activityTypes.contains("expense_restored"))
        assertTrue(activityTypes.contains("data_imported"))
    }

    @Test
    fun expense_decodesItemizedReceiptInputFromContractJson() {
        val raw = """
            {
              "id": "exp_goa_dinner",
              "group_id": "g_goa",
              "description": "Beachside Dinner",
              "total_minor": 3000,
              "currency": "USD",
              "category": "dining",
              "date": "2026-12-25",
              "notes": "Split itemized",
              "receipt_uri": null,
              "payers": [{ "user_id": "u_self", "paid_minor": 3000 }],
              "split_mode": "itemized",
              "shares": [
                { "user_id": "u_self", "owed_minor": 1500, "percent_bp": null, "weight": null, "adjustment_minor": null },
                { "user_id": "u_alex", "owed_minor": 1500, "percent_bp": null, "weight": null, "adjustment_minor": null }
              ],
              "itemized": {
                "items": [{ "name": "Pasta", "amount_minor": 2400, "quantity": 1, "assigned_user_ids": ["u_self", "u_alex"] }],
                "tax_minor": 240,
                "tip_minor": 360,
                "discount_minor": 0
              },
              "comments": [],
              "recurring_rule_id": null,
              "created_by": "u_self",
              "created_at": "2026-12-25T10:30:00Z",
              "updated_at": "2026-12-25T10:30:00Z",
              "is_deleted": false,
              "deleted_at": null
            }
        """.trimIndent()

        val expense = SplitwiseJson.decodeFromString(Expense.serializer(), raw)
        assertEquals("exp_goa_dinner", expense.id)
        assertEquals(SplitMode.ITEMIZED, expense.splitMode)
        assertNotNull(expense.itemized)
        assertEquals(1, expense.itemized?.items?.size)
        assertEquals("Pasta", expense.itemized?.items?.first()?.name)
        assertEquals(240L, expense.itemized?.taxMinor)
        assertEquals(360L, expense.itemized?.tipMinor)
    }

    @Test
    fun groupInsightTotal_acceptsNullGroupIdForNonGroupExpenses() {
        val raw = """{"group_id":null,"name":"Non-group","total_minor":4500,"your_share_minor":2250,"expense_count":2}"""
        val decoded = SplitwiseJson.decodeFromString(GroupInsightTotal.serializer(), raw)
        assertNull(decoded.groupId)
        assertEquals("Non-group", decoded.name)
        assertEquals(4500L, decoded.totalMinor)
    }

    @Test
    fun booleanFlags_encodeAsNonNullBooleans() {
        val groupsReq = SplitwiseJson.encodeToString(ListGroupsRequest.serializer(), ListGroupsRequest())
        assertTrue(groupsReq.contains("\"include_archived\":false"))

        val searchReq = SplitwiseJson.encodeToString(SearchExpensesRequest.serializer(), SearchExpensesRequest())
        assertTrue(searchReq.contains("\"include_deleted\":false"))

        val settlementsReq = SplitwiseJson.encodeToString(ListSettlementsRequest.serializer(), ListSettlementsRequest())
        assertTrue(settlementsReq.contains("\"include_deleted\":false"))

        val csvReq = SplitwiseJson.encodeToString(ExportCsvRequest.serializer(), ExportCsvRequest())
        assertTrue(csvReq.contains("\"include_deleted\":false"))
    }

    @Test
    fun updateProfileRequest_distinguishesEmptyClearFromNullUnchanged() {
        val req = UpdateProfileRequest(name = "Priya", email = "", phone = null, upiId = "p@upi")
        val json = SplitwiseJson.encodeToString(UpdateProfileRequest.serializer(), req)
        assertTrue(json.contains("\"email\":\"\""))
        assertTrue(json.contains("\"phone\":null"))
        assertTrue(json.contains("\"upi_id\":\"p@upi\""))
    }

    @Test
    fun activityItem_roundTripsWithNullOptionalImpact() {
        val raw = """
            {
              "id": "act_99",
              "activity_type": "group_created",
              "timestamp": "2026-12-25T10:00:00Z",
              "actor_id": "u_self",
              "group_id": "g_goa",
              "expense_id": null,
              "settlement_id": null,
              "summary": "You created group Goa Trip",
              "currency": null,
              "user_net_impact_minor": null
            }
        """.trimIndent()
        val item = SplitwiseJson.decodeFromString(ActivityItem.serializer(), raw)
        assertEquals(ActivityType.GROUP_CREATED, item.activityType)
        assertNull(item.userNetImpactMinor)
        assertNull(item.currency)
    }
}
