package com.srijeesolution.rojgaarwaala.data.repository

import com.srijeesolution.rojgaarwaala.data.remote.model.ApplicationPackResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.PackOrderRequest
import com.srijeesolution.rojgaarwaala.data.remote.model.VerifyPaymentRequest
import com.srijeesolution.rojgaarwaala.data.remote.model.JobApplicationApiResponse
import com.srijeesolution.rojgaarwaala.domain.repository.JobApplicationRepository
import com.srijeesolution.rojgaarwaala.network.constant.NetworkBaseUrls.Companion.BASE_URL
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.network.handler.BaseApiResponse
import com.srijeesolution.rojgaarwaala.network.retorfit.RetrofitApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MultipartBody
import okhttp3.RequestBody
import javax.inject.Inject

class JobApplicationRepositoryImpl @Inject constructor() : JobApplicationRepository, BaseApiResponse() {

    override fun submitApplication(
        fullName: RequestBody,
        phone: RequestBody,
        email: RequestBody,
        videoId: RequestBody?,
        scheduledImageId: RequestBody?,
        jobTitle: RequestBody?,
        resume: MultipartBody.Part,
    ): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall {
            RetrofitApiService.create(BASE_URL).submitJobApplication(
                fullName = fullName,
                phone = phone,
                email = email,
                videoId = videoId,
                scheduledImageId = scheduledImageId,
                jobTitle = jobTitle,
                resume = resume,
            )
        })
    }.flowOn(Dispatchers.IO)

    override fun createPaymentOrder(applicationId: Int, packId: Int?): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall {
            RetrofitApiService.create(BASE_URL).createJobApplicationOrder(applicationId, PackOrderRequest(packId))
        })
    }.flowOn(Dispatchers.IO)

    override fun getPacks(videoId: Int?): Flow<ApiResult<ApplicationPackResponse>> = flow {
        emit(safeApiCall { RetrofitApiService.create(BASE_URL).getApplicationPacks(videoId) })
    }.flowOn(Dispatchers.IO)

    override fun orderPack(packId: Int): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall { RetrofitApiService.create(BASE_URL).orderApplicationPack(PackOrderRequest(packId)) })
    }.flowOn(Dispatchers.IO)

    override fun verifyPack(orderId: String): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall { RetrofitApiService.create(BASE_URL).verifyApplicationPack(VerifyPaymentRequest(orderId)) })
    }.flowOn(Dispatchers.IO)

    override fun verifyPayment(
        applicationId: Int,
        request: VerifyPaymentRequest,
    ): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall {
            RetrofitApiService.create(BASE_URL).verifyJobApplicationPayment(applicationId, request)
        })
    }.flowOn(Dispatchers.IO)

    override fun markPaymentFailed(applicationId: Int): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall {
            RetrofitApiService.create(BASE_URL).markJobApplicationPaymentFailed(applicationId)
        })
    }.flowOn(Dispatchers.IO)

    override fun getApplication(applicationId: Int): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall {
            RetrofitApiService.create(BASE_URL).getJobApplication(applicationId)
        })
    }.flowOn(Dispatchers.IO)

    override fun getMyApplications(): Flow<ApiResult<JobApplicationApiResponse>> = flow {
        emit(safeApiCall {
            RetrofitApiService.create(BASE_URL).getMyJobApplications()
        })
    }.flowOn(Dispatchers.IO)
}
