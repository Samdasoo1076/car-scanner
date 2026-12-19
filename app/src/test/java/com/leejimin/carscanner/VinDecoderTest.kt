package com.leejimin.carscanner

import com.leejimin.carscanner.core.VinDecoder
import com.leejimin.carscanner.core.VinDecoder.Manufacturer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * VIN 해석:
 * - 국내 WMI/VDS로 제조사·차종·배기량·연식 판별(티볼리·모닝·아반떼·쉐보레·르노 등)
 * - 매핑되지 않은 차종은 제조사 + 연식으로만 표시(다른 차 이름으로 오표시하지 않음)
 * - 형식이 깨진 VIN은 null
 */
class VinDecoderTest {

    private fun roundTrip(vin: String): VinDecoder.VehicleIdentity {
        val id = VinDecoder.decode(vin)
        assertNotNull(vin, id)
        assertEquals("VIN은 대문자로 정규화", vin.uppercase(), id!!.vin)
        assertEquals("17자리", 17, vin.length)
        assertTrue(id.displayName.isNotBlank())
        return id
    }

    // ------------------------------------------------------------------ 국산차

    @Test
    fun decodesSsangYongTivoliKpb() {
        val id = roundTrip("KPBXH3AR1GP110981")
        assertEquals(Manufacturer.KGM_SSANGYONG, id.manufacturer)
        assertEquals("티볼리 1.6", id.model)
        assertEquals(1597, id.displacementCc)
        assertEquals(2016, id.modelYear)
        assertEquals("가솔린", id.fuelTypeHint)
        assertEquals("KGM(쌍용) 티볼리 1.6 · 2016년식", id.displayName)
    }

    @Test
    fun decodesSsangYongTivoliKpt26() {
        val id = roundTrip("KPT26B1VSGP122061")
        assertEquals(Manufacturer.KGM_SSANGYONG, id.manufacturer)
        assertEquals("티볼리 1.6", id.model)
        assertEquals(1598, id.displacementCc)
        assertEquals(2016, id.modelYear)
        assertEquals("KGM(쌍용) 티볼리 1.6 · 2016년식", id.displayName)
    }

    @Test
    fun decodesKgmKorandoAndRexton() {
        val korando = roundTrip("KPBBA3AK1EP167519")
        assertEquals(Manufacturer.KGM_SSANGYONG, korando.manufacturer)
        assertEquals("코란도", korando.model)
        assertNull("코란도는 배기량이 엔진별로 달라 단정하지 않는다", korando.displacementCc)
        assertEquals(2014, korando.modelYear)

        val rexton = roundTrip("KPBGA2AE1JP020604")
        assertEquals(Manufacturer.KGM_SSANGYONG, rexton.manufacturer)
        assertEquals("렉스턴 (G4) 2.2 디젤", rexton.model)
        assertEquals(2157, rexton.displacementCc)
        assertEquals("디젤", rexton.fuelTypeHint)
        assertEquals(2018, rexton.modelYear)
    }

    @Test
    fun decodesKiaMorningTa() {
        val id = roundTrip("KNAB2511BGT123456")
        assertEquals(Manufacturer.KIA, id.manufacturer)
        assertEquals("모닝 (TA) 1.0", id.model)
        assertEquals(998, id.displacementCc)
        assertEquals(2016, id.modelYear)
        assertEquals("기아 모닝 (TA) 1.0 · 2016년식", id.displayName)
        // 2014년식 모닝/피칸토 예시도 같은 VDS(KNAB)다.
        val older = roundTrip("KNABX511AET817159")
        assertEquals("모닝 (TA) 1.0", older.model)
        assertEquals(2014, older.modelYear)
    }

    @Test
    fun decodesKiaRay() {
        val id = roundTrip("KNACH811BJT186918")
        assertEquals(Manufacturer.KIA, id.manufacturer)
        assertEquals("레이 1.0", id.model)
        assertEquals(998, id.displacementCc)
        assertEquals(2018, id.modelYear)
        assertEquals("기아 레이 1.0 · 2018년식", id.displayName)
    }

    @Test
    fun decodesKiaK3() {
        val id = roundTrip("KNAF141BEKA823822")
        assertEquals(Manufacturer.KIA, id.manufacturer)
        assertEquals("K3 1.6", id.model)
        assertEquals(1598, id.displacementCc)
        assertEquals(2019, id.modelYear)
    }

    @Test
    fun decodesKiaK5ByTrimAndDisplacement() {
        val turbo = roundTrip("KNAG6412BLA072921")
        assertEquals(Manufacturer.KIA, turbo.manufacturer)
        assertEquals("K5 1.6 터보", turbo.model)
        assertEquals(1598, turbo.displacementCc)
        assertEquals(2020, turbo.modelYear)

        val twoLitre = roundTrip("KNAG241ABNA176622")
        assertEquals("K5 2.0", twoLitre.model)
        assertEquals(1999, twoLitre.displacementCc)
        assertEquals(2022, twoLitre.modelYear)

        // 5번째 글자로 배기량을 가릴 수 없는 K5는 모델만 표시한다.
        val unknownTrim = roundTrip("KNAGX412BJA123456")
        assertEquals("K5", unknownTrim.model)
        assertNull(unknownTrim.displacementCc)
    }

    @Test
    fun decodesKiaSportageNq5() {
        val id = roundTrip("KNAPU81BGNK006049")
        assertEquals(Manufacturer.KIA, id.manufacturer)
        assertEquals("스포티지 (NQ5) 1.6 터보", id.model)
        assertEquals(1598, id.displacementCc)
        assertEquals(2022, id.modelYear)

        val hybrid = roundTrip("KNAPW81GBRK107099")
        assertEquals("스포티지 (NQ5) 1.6 하이브리드", hybrid.model)
        assertEquals("하이브리드", hybrid.fuelTypeHint)
        assertEquals(2024, hybrid.modelYear)
    }

    @Test
    fun decodesKiaSorentoUmAndMq4() {
        val um = roundTrip("KNAPK81BDGA243645")
        assertEquals(Manufacturer.KIA, um.manufacturer)
        assertEquals("쏘렌토 (UM) 2.2 디젤", um.model)
        assertEquals(2199, um.displacementCc)
        assertEquals(2016, um.modelYear)

        val mq4Hybrid = roundTrip("KNARH81GDNA083361")
        assertEquals(Manufacturer.KIA, mq4Hybrid.manufacturer)
        assertEquals("쏘렌토 (MQ4) 1.6 하이브리드", mq4Hybrid.model)
        assertEquals(1598, mq4Hybrid.displacementCc)
        assertEquals("하이브리드", mq4Hybrid.fuelTypeHint)
        assertEquals(2022, mq4Hybrid.modelYear)

        val mq4Diesel = roundTrip("KNARJ81BGMA004818")
        assertEquals("쏘렌토 (MQ4) 2.2 디젤", mq4Diesel.model)
        assertEquals(2151, mq4Diesel.displacementCc)
        assertEquals(2021, mq4Diesel.modelYear)
    }

    @Test
    fun decodesHyundaiAvanteCn7() {
        val id = roundTrip("KMHLM41EERU568488")
        assertEquals(Manufacturer.HYUNDAI, id.manufacturer)
        assertEquals("아반떼 (CN7) 1.6", id.model)
        assertEquals(1598, id.displacementCc)
        assertEquals(2024, id.modelYear)
        assertEquals("현대 아반떼 (CN7) 1.6 · 2024년식", id.displayName)

        val hybrid = roundTrip("KMHLL41JGPU062883")
        assertEquals("아반떼 (CN7) 하이브리드", hybrid.model)
        assertEquals(1580, hybrid.displacementCc)
        assertEquals("하이브리드", hybrid.fuelTypeHint)
        assertEquals(2023, hybrid.modelYear)
    }

    @Test
    fun decodesHyundaiSonataDn8() {
        val twoLitre = roundTrip("KMHL141EBPA291630")
        assertEquals(Manufacturer.HYUNDAI, twoLitre.manufacturer)
        assertEquals("쏘나타 (DN8) 2.0", twoLitre.model)
        assertEquals(1999, twoLitre.displacementCc)
        assertEquals(2023, twoLitre.modelYear)

        val turbo = roundTrip("KMHL3412BNA197317")
        assertEquals("쏘나타 (DN8) 1.6 터보", turbo.model)
        assertEquals(1598, turbo.displacementCc)
        assertEquals(2022, turbo.modelYear)

        val hybrid = roundTrip("KMHL341JBMA026243")
        assertEquals("쏘나타 (DN8) 하이브리드", hybrid.model)
        assertEquals(1999, hybrid.displacementCc)
        assertEquals("하이브리드", hybrid.fuelTypeHint)
        assertEquals(2021, hybrid.modelYear)
    }

    @Test
    fun decodesHyundaiGrandeurIgByEngine() {
        val twoFour = roundTrip("KMHF141CBKA190824")
        assertEquals(Manufacturer.HYUNDAI, twoFour.manufacturer)
        assertEquals("그랜저 IG 2.4", twoFour.model)
        assertEquals(2359, twoFour.displacementCc)
        assertEquals(2019, twoFour.modelYear)

        val twoFive = roundTrip("KMHF141DBLA397152")
        assertEquals("그랜저 IG 2.5", twoFive.model)
        assertEquals(2497, twoFive.displacementCc)
        assertEquals(2020, twoFive.modelYear)

        val threeLitre = roundTrip("KMHF341EBKA227780")
        assertEquals("그랜저 IG 3.0", threeLitre.model)
        assertEquals(2999, threeLitre.displacementCc)

        val lpg = roundTrip("KMHF141NBNA492086")
        assertEquals("그랜저 IG 3.0 LPG", lpg.model)
        assertEquals("LPG", lpg.fuelTypeHint)
    }

    @Test
    fun decodesHyundaiCasperTucsonSantaFe() {
        val casper = roundTrip("KMHB3518BPW018186")
        assertEquals(Manufacturer.HYUNDAI, casper.manufacturer)
        assertEquals("캐스퍼 1.0", casper.model)
        assertEquals(998, casper.displacementCc)
        assertEquals(2023, casper.modelYear)

        val tucson = roundTrip("KM8J3CA46JU630724")
        assertEquals(Manufacturer.HYUNDAI, tucson.manufacturer)
        assertEquals("투싼", tucson.model)
        assertNull("투싼은 엔진별 배기량이 달라 단정하지 않는다", tucson.displacementCc)
        assertEquals(2018, tucson.modelYear)

        val santaFe = roundTrip("KM8S5DA10MU002981")
        assertEquals(Manufacturer.HYUNDAI, santaFe.manufacturer)
        assertEquals("싼타페", santaFe.model)
        assertEquals(2021, santaFe.modelYear)

        val usSantaFe = roundTrip("5NMP34G11RH012053")
        assertEquals(Manufacturer.HYUNDAI, usSantaFe.manufacturer)
        assertEquals("싼타페", usSantaFe.model)
        assertEquals(2024, usSantaFe.modelYear)
    }

    // ------------------------------------------------------------------ 수입차 WMI

    @Test
    fun mapsImportManufacturerWmis() {
        val bmw = roundTrip("WBA8E9C50GK123456")
        assertEquals(Manufacturer.BMW, bmw.manufacturer)

        val mercedes = roundTrip("WDD213042JA123456")
        assertEquals(Manufacturer.MERCEDES, mercedes.manufacturer)
        assertEquals("메르세데스-벤츠 · 2018년식", mercedes.displayName)

        val mercedesNew = roundTrip("W1K213042JA123456")
        assertEquals(Manufacturer.MERCEDES, mercedesNew.manufacturer)

        val tesla = roundTrip("5YJ3E1EA1JF123456")
        assertEquals(Manufacturer.TESLA, tesla.manufacturer)

        val teslaTexas = roundTrip("7SAYGDEE5PF123456")
        assertEquals(Manufacturer.TESLA, teslaTexas.manufacturer)

        val teslaChina = roundTrip("LRW3E1EA1PC123456")
        assertEquals(Manufacturer.TESLA, teslaChina.manufacturer)
    }

    @Test
    fun mapsMoreImportWmis() {
        assertEquals(Manufacturer.TOYOTA, roundTrip("JTDKARFU1J3012345").manufacturer)
        assertEquals(Manufacturer.HONDA, roundTrip("JHMCR6F50HC123456").manufacturer)
        assertEquals(Manufacturer.NISSAN, roundTrip("JN1TANT32J0123456").manufacturer)
        assertEquals(Manufacturer.VOLKSWAGEN, roundTrip("WVWZZZ1KZAW123456").manufacturer)
        assertEquals(Manufacturer.AUDI, roundTrip("WAUZZZ8K9BA123456").manufacturer)
        assertEquals(Manufacturer.VOLVO, roundTrip("YV1CZ5920J1234567").manufacturer)
        assertEquals(Manufacturer.FORD, roundTrip("1FA6P8CF5H5123456").manufacturer)
    }

    // ------------------------------------------------------------------ 쉐보레·르노·제네시스

    @Test
    fun decodesChevroletGmKoreaModels() {
        val trax = roundTrip("KLABA76BDJB724966")
        assertEquals(Manufacturer.CHEVROLET_GM, trax.manufacturer)
        assertEquals("트랙스 1.4 터보", trax.model)
        assertEquals(1362, trax.displacementCc)
        assertEquals(2018, trax.modelYear)
        assertEquals("쉐보레(GM) 트랙스 1.4 터보 · 2018년식", trax.displayName)

        val cruze = roundTrip("KLANA69MDHK615804")
        assertEquals("크루즈 1.4 터보", cruze.model)
        assertEquals(1399, cruze.displacementCc)
        assertEquals(2017, cruze.modelYear)

        val malibu = roundTrip("KLAZA69SDHB768083")
        assertEquals("말리부", malibu.model)
        assertNull("말리부는 1.5T/2.0T가 있어 단정하지 않는다", malibu.displacementCc)
        assertEquals(2017, malibu.modelYear)

        val spark = roundTrip("KLYDC487DHC237775")
        assertEquals("스파크 1.0", spark.model)
        assertEquals(999, spark.displacementCc)
        assertEquals(2017, spark.modelYear)

        val usSpark = roundTrip("KL8CD6SA3GC562230")
        assertEquals(Manufacturer.CHEVROLET_GM, usSpark.manufacturer)
        assertEquals("스파크", usSpark.model)
        assertEquals(2016, usSpark.modelYear)

        val gmUs = roundTrip("1G1BE5SM9H7155519")
        assertEquals(Manufacturer.CHEVROLET_GM, gmUs.manufacturer)
        assertEquals(2017, gmUs.modelYear)
    }

    @Test
    fun decodesRenaultKoreaSm6Qm6() {
        val sm6 = roundTrip("KNMA4B2RMPP005398")
        assertEquals(Manufacturer.RENAULT_KOREA, sm6.manufacturer)
        assertEquals("SM6", sm6.model)
        assertNull("SM6는 엔진이 여러 종류라 배기량을 단정하지 않는다", sm6.displacementCc)
        assertEquals(2023, sm6.modelYear)
        assertEquals("르노코리아 SM6 · 2023년식", sm6.displayName)

        val qm6 = roundTrip("KNME5C2M9HP009033")
        assertEquals(Manufacturer.RENAULT_KOREA, qm6.manufacturer)
        assertEquals("QM6", qm6.model)
        assertEquals(2017, qm6.modelYear)
    }

    @Test
    fun mapsGenesisWmi() {
        val sedan = roundTrip("KMTFB4SC8MU461515")
        assertEquals(Manufacturer.GENESIS, sedan.manufacturer)
        assertEquals(2021, sedan.modelYear)
        assertEquals("제네시스 · 2021년식", sedan.displayName)

        val suv = roundTrip("KMUHCESC0PU024454")
        assertEquals(Manufacturer.GENESIS, suv.manufacturer)
        assertEquals(2023, suv.modelYear)
    }

    // ------------------------------------------------------------------ 폴백·오표시 방지

    @Test
    fun unmappedModelFallsBackToManufacturerAndYearOnly() {
        val kia = roundTrip("KNAX12345J1123456")
        assertEquals(Manufacturer.KIA, kia.manufacturer)
        assertNull(kia.model)
        assertNull(kia.displacementCc)
        assertEquals(2018, kia.modelYear)
        assertEquals("기아 · 2018년식", kia.displayName)
        assertFalse("모르는 기아 차를 모닝으로 오표시하면 안 된다", kia.displayName.contains("모닝"))

        val kgm = roundTrip("KPTAB1234J1123456")
        assertEquals(Manufacturer.KGM_SSANGYONG, kgm.manufacturer)
        assertNull(kgm.model)
        assertEquals("KGM(쌍용) · 2018년식", kgm.displayName)
        assertFalse("모르는 KGM 차를 티볼리로 오표시하면 안 된다", kgm.displayName.contains("티볼리"))
    }

    @Test
    fun unknownWmiStillShowsYearWithoutGuessingBrand() {
        val id = roundTrip("ZZZ123456J1123456")
        assertEquals(Manufacturer.UNKNOWN, id.manufacturer)
        assertNull(id.model)
        assertNull(id.displacementCc)
        assertEquals(2018, id.modelYear)
        assertEquals("알 수 없는 제조사 · 2018년식", id.displayName)
    }

    @Test
    fun yearFromTenthCharacter() {
        assertEquals(2001, VinDecoder.modelYear('1'))
        assertEquals(2009, VinDecoder.modelYear('9'))
        assertEquals(2010, VinDecoder.modelYear('A'))
        assertEquals(2016, VinDecoder.modelYear('G'))
        assertEquals(2018, VinDecoder.modelYear('J'))
        assertEquals(2022, VinDecoder.modelYear('N'))
        assertEquals(2023, VinDecoder.modelYear('P'))
        assertEquals(2024, VinDecoder.modelYear('R'))
        assertEquals(2025, VinDecoder.modelYear('S'))
        assertEquals(2026, VinDecoder.modelYear('T'))
        assertEquals(2030, VinDecoder.modelYear('Y'))
        assertEquals(2020, VinDecoder.modelYear('l'))
        assertNull(VinDecoder.modelYear('U'))
        assertNull(VinDecoder.modelYear('Z'))
        assertNull(VinDecoder.modelYear('0'))
        assertNull(VinDecoder.modelYear('I'))
    }

    @Test
    fun invalidVinsReturnNull() {
        assertNull(VinDecoder.decode(null))
        assertNull(VinDecoder.decode(""))
        assertNull(VinDecoder.decode("   "))
        assertNull("16자리", VinDecoder.decode("KNAB2511BGT12345"))
        assertNull("18자리", VinDecoder.decode("KNAB2511BGT1234567"))
        assertNull("I 포함", VinDecoder.decode("KNAB2511BG I123456".replace(" ", "")))
        assertNull("O 포함", VinDecoder.decode("KNAB2511BGT12345O"))
        assertNull("Q 포함", VinDecoder.decode("QNAB2511BGT123456"))
        assertNull("내부 공백", VinDecoder.decode("KNAB2511 BGT123456"))
        assertNull("기호", VinDecoder.decode("KNAB-2511BGT12345"))
        assertFalse(VinDecoder.isValid("KNAB2511BGT12345"))
        assertTrue(VinDecoder.isValid("knab2511bgt123456"))
    }

    @Test
    fun lowercaseVinIsNormalized() {
        val id = roundTrip("knab2511bgt123456")
        assertEquals("KNAB2511BGT123456", id.vin)
        assertEquals(Manufacturer.KIA, id.manufacturer)
        assertEquals("기아 모닝 (TA) 1.0 · 2016년식", id.displayName)
    }

    @Test
    fun demoVehicleVinDecodesToMorning() {
        val id = roundTrip("KNAB2511BGT123456")
        assertEquals(Manufacturer.KIA, id.manufacturer)
        assertEquals("모닝 (TA) 1.0", id.model)
        assertEquals(998, id.displacementCc)
    }
}
