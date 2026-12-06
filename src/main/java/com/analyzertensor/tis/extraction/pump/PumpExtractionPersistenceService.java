package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ResolvedParameter;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ResolvedPump;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ResolvedValue;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ResolvedWarning;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ValidatedPumpExtraction;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.PumpParameterRepository;
import com.analyzertensor.tis.persistence.repository.PumpRequirementRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.persistence.repository.ValidationWarningRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotently persists pump extraction results, value ledgers, and validation warnings
 * inside a single ACID transaction per tender.
 */
@Service
public class PumpExtractionPersistenceService {

    private static final Set<ExtractedValueTargetType> PUMP_TARGET_TYPES = Set.of(
            ExtractedValueTargetType.PUMP_REQUIREMENT,
            ExtractedValueTargetType.PUMP_PARAMETER,
            ExtractedValueTargetType.PUMP_QUANTITY
    );

    private final TenderRepository tenderRepository;
    private final PumpRequirementRepository pumpRequirementRepository;
    private final PumpParameterRepository pumpParameterRepository;
    private final ExtractedValueRepository extractedValueRepository;
    private final ValidationWarningRepository validationWarningRepository;
    private final ObjectMapper objectMapper;

    public PumpExtractionPersistenceService(
            TenderRepository tenderRepository,
            PumpRequirementRepository pumpRequirementRepository,
            PumpParameterRepository pumpParameterRepository,
            ExtractedValueRepository extractedValueRepository,
            ValidationWarningRepository validationWarningRepository,
            ObjectMapper objectMapper) {
        this.tenderRepository = tenderRepository;
        this.pumpRequirementRepository = pumpRequirementRepository;
        this.pumpParameterRepository = pumpParameterRepository;
        this.extractedValueRepository = extractedValueRepository;
        this.validationWarningRepository = validationWarningRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public List<PumpRequirementEntity> replacePumpExtractionResults(
            UUID tenderId,
            ValidatedPumpExtraction validated) {
        TenderEntity tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));

        // Idempotent replacement of prior pump-domain records
        validationWarningRepository.deleteByTenderIdAndTargetTypeIn(tenderId, PUMP_TARGET_TYPES);
        validationWarningRepository.deleteByTenderIdAndTargetTypeIsNull(tenderId);
        pumpParameterRepository.deleteByTenderId(tenderId);
        extractedValueRepository.deleteByTenderIdAndTargetTypeIn(tenderId, PUMP_TARGET_TYPES);
        pumpRequirementRepository.deleteByTenderId(tenderId);
        pumpRequirementRepository.flush();

        Map<String, UUID> pumpCodeToId = new LinkedHashMap<>();
        List<PumpRequirementEntity> savedPumps = new ArrayList<>();
        List<PumpParameterEntity> paramEntities = new ArrayList<>();
        List<ExtractedValueEntity> valueEntities = new ArrayList<>();
        Map<PumpParameterEntity, UUID> pendingEffectiveLinks = new LinkedHashMap<>();

        for (ResolvedPump rp : validated.pumps()) {
            UUID pumpId = UUID.randomUUID();
            pumpCodeToId.put(rp.pumpCode(), pumpId);

            PumpRequirementEntity pumpEntity = new PumpRequirementEntity(
                    pumpId,
                    tender,
                    rp.pumpCode(),
                    rp.pumpName(),
                    rp.pumpTag(),
                    rp.pumpCategory(),
                    rp.configuration(),
                    rp.quantity().totalQuantity(),
                    rp.quantity().status(),
                    rp.quantity().workingCount(),
                    rp.quantity().standbyCount(),
                    rp.quantity().sourceWording(),
                    rp.classificationConfidence(),
                    rp.classificationEvidence(),
                    serializeJson(rp.specialRequirements()),
                    rp.primarySourceReference()
            );
            savedPumps.add(pumpEntity);

            for (ResolvedValue qv : rp.quantity().values()) {
                valueEntities.add(toExtractedValueEntity(
                        tender, ExtractedValueTargetType.PUMP_QUANTITY, pumpId, qv));
            }

            for (ResolvedParameter param : rp.parameters()) {
                UUID paramId = UUID.randomUUID();
                PumpParameterEntity paramEntity = new PumpParameterEntity(
                        paramId,
                        pumpEntity,
                        param.group(),
                        param.canonicalName(),
                        param.displayLabel(),
                        null,
                        param.status()
                );
                paramEntities.add(paramEntity);

                for (ResolvedValue pv : param.values()) {
                    ExtractedValueEntity valEntity = toExtractedValueEntity(
                            tender, ExtractedValueTargetType.PUMP_PARAMETER, paramId, pv);
                    valueEntities.add(valEntity);
                    if (pv.resolutionState() == ResolutionState.EFFECTIVE) {
                        pendingEffectiveLinks.put(paramEntity, valEntity.getId());
                    }
                }
            }
        }

        if (!savedPumps.isEmpty()) {
            pumpRequirementRepository.saveAll(savedPumps);
        }
        if (!paramEntities.isEmpty()) {
            pumpParameterRepository.saveAll(paramEntities);
        }
        if (!valueEntities.isEmpty()) {
            extractedValueRepository.saveAll(valueEntities);
        }
        if (!pendingEffectiveLinks.isEmpty()) {
            for (Map.Entry<PumpParameterEntity, UUID> entry : pendingEffectiveLinks.entrySet()) {
                entry.getKey().setEffectiveValueId(entry.getValue());
            }
            pumpParameterRepository.saveAll(pendingEffectiveLinks.keySet());
        }

        List<ValidationWarningEntity> warningEntities = new ArrayList<>();
        for (ResolvedWarning w : validated.warnings()) {
            UUID targetId = w.pumpCodeHint() != null ? pumpCodeToId.get(w.pumpCodeHint()) : null;
            warningEntities.add(new ValidationWarningEntity(
                    UUID.randomUUID(),
                    tender,
                    w.severity(),
                    w.warningType(),
                    w.targetType(),
                    targetId,
                    w.message(),
                    serializeJson(w.details()),
                    w.primarySource(),
                    w.secondarySource()
            ));
        }
        if (!warningEntities.isEmpty()) {
            validationWarningRepository.saveAll(warningEntities);
        }

        return savedPumps;
    }

    private ExtractedValueEntity toExtractedValueEntity(
            TenderEntity tender,
            ExtractedValueTargetType targetType,
            UUID targetId,
            ResolvedValue v) {
        return new ExtractedValueEntity(
                UUID.randomUUID(),
                tender,
                v.sourceReference(),
                targetType,
                targetId,
                v.rawValue(),
                v.normalizedValue(),
                v.normalizedNumeric(),
                v.unitOriginal(),
                v.unitNormalized(),
                v.status(),
                v.precedenceRank(),
                v.resolutionState(),
                null,
                v.confidence(),
                v.evidenceText(),
                v.interpretationNotes()
        );
    }

    private String serializeJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof List<?> list && list.isEmpty()) {
            return null;
        }
        if (value instanceof Map<?, ?> map && map.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize JSON metadata", ex);
        }
    }
}
