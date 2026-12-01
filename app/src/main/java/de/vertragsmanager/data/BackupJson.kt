package de.vertragsmanager.data

import de.vertragsmanager.domain.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal data class BackupDocument(val id: String, val contractId: String, val name: String, val mime: String)
internal data class BackupContent(
    val contracts: List<Contract>,
    val attachments: List<BackupDocument>,
    val profile: Profile
)

internal const val MAX_ENTRIES = 10_000
internal const val MAX_TEXT = 8_000
internal val dateRange = LocalDate.of(1900, 1, 1)..LocalDate.of(2200, 12, 31)

internal fun validate(contract: Contract) {
    canonicalId(contract.id)
    require(contract.title.isNotBlank() && contract.provider.isNotBlank()) { "Titel und Anbieter sind Pflichtfelder." }
    require(listOf(contract.title, contract.provider, contract.customerNumber, contract.contractNumber,
        contract.plan, contract.notes, contract.paymentMethod, contract.providerAddress).all { it.length <= MAX_TEXT })
    require(contract.amountCents >= 0 && contract.minimumMonths in 0..1200 &&
        contract.renewalMonths in 0..1200 && contract.noticeValue in 0..3650)
    require(listOfNotNull(contract.start, contract.nextDebit, contract.cancellation).all { it in dateRange })
}

internal fun validate(profile: Profile) {
    require(profile.name.length <= MAX_TEXT && profile.address.length <= MAX_TEXT)
}

internal fun canonicalId(id: String): String = id.also { require(UUID.fromString(it).toString() == it) }

internal object BackupJson {
    fun encode(data: BackupContent): JSONObject = JSONObject()
        .put("profile", JSONObject().put("name", data.profile.name).put("address", data.profile.address))
        .put("contracts", JSONArray(data.contracts.map(::encodeContract)))
        .put("attachments", JSONArray(data.attachments.map {
            JSONObject().put("id", it.id).put("contractId", it.contractId).put("name", it.name).put("mime", it.mime)
        }))

    fun decode(json: JSONObject): BackupContent {
        val profile = json.getJSONObject("profile").let {
            Profile(it.getString("name"), it.getString("address")).also(::validate)
        }
        val contracts = objects(json.getJSONArray("contracts")).map(::decodeContract)
        val ids = contracts.mapTo(hashSetOf()) { it.id }
        require(ids.size == contracts.size)
        val attachments = objects(json.getJSONArray("attachments")).map {
            BackupDocument(canonicalId(it.getString("id")), canonicalId(it.getString("contractId")),
                it.getString("name"), it.getString("mime")).also { item ->
                require(item.contractId in ids && item.mime in DOCUMENT_TYPES && item.name.length in 1..255)
            }
        }
        require(attachments.distinctBy { it.id }.size == attachments.size)
        return BackupContent(contracts, attachments, profile)
    }

    private fun objects(array: JSONArray): List<JSONObject> {
        require(array.length() <= MAX_ENTRIES)
        return List(array.length(), array::getJSONObject)
    }

    private fun encodeContract(c: Contract): JSONObject = JSONObject()
        .put("id", c.id).put("title", c.title).put("provider", c.provider).put("category", c.category.name)
        .put("customerNumber", c.customerNumber).put("contractNumber", c.contractNumber)
        .put("plan", c.plan).put("notes", c.notes).put("amountCents", c.amountCents.toString())
        .put("interval", c.interval.name).put("paymentMethod", c.paymentMethod).put("start", c.start.toString())
        .put("nextDebit", c.nextDebit?.toString() ?: JSONObject.NULL)
        .put("minimumMonths", c.minimumMonths).put("renewalMonths", c.renewalMonths)
        .put("noticeValue", c.noticeValue).put("noticeUnit", c.noticeUnit.name).put("status", c.status.name)
        .put("cancellation", c.cancellation?.toString() ?: JSONObject.NULL).put("providerAddress", c.providerAddress)

    private fun decodeContract(j: JSONObject): Contract = Contract(
        id = j.getString("id"), title = j.getString("title"), provider = j.getString("provider"),
        category = Category.valueOf(j.getString("category")), customerNumber = j.getString("customerNumber"),
        contractNumber = j.getString("contractNumber"), plan = j.getString("plan"), notes = j.getString("notes"),
        amountCents = j.getString("amountCents").toLong(), interval = Interval.valueOf(j.getString("interval")),
        paymentMethod = j.getString("paymentMethod"), start = LocalDate.parse(j.getString("start")),
        nextDebit = if (j.isNull("nextDebit")) null else LocalDate.parse(j.getString("nextDebit")),
        minimumMonths = j.getInt("minimumMonths"), renewalMonths = j.getInt("renewalMonths"),
        noticeValue = j.getInt("noticeValue"), noticeUnit = NoticeUnit.valueOf(j.getString("noticeUnit")),
        status = Status.valueOf(j.getString("status")),
        cancellation = if (j.isNull("cancellation")) null else LocalDate.parse(j.getString("cancellation")),
        providerAddress = j.getString("providerAddress")
    ).also(::validate)
}
