import numpy as np
import math

def compute_depth_of_tree(N):
    '''computes the depth of the tree (log(number of element to store))'''

    depth = math.ceil(math.log(N,2))
    return depth

def compute_nb_blocks_per_bucket(N):
    '''computes the number of blocks per bucket'''

    nb_blocks_per_bucket = 1 if N==1 else math.ceil(math.log(N,2))
    return nb_blocks_per_bucket

def get_tag_size():
    '''returns the size of a tag (32 bytes)'''
    return int(32)

def get_IV_size():
    '''returns the size of IV for AES encryption (16 bytes)'''
    return int(16)

def get_AES_input_size():
    '''returns the number of bytes that an AES block takes as input (32 bytes)'''
    return int(32)

def get_AES_output_size():
    '''returns the number of bytes that an AES block outputs (32 bytes)'''
    return int(32)

def get_proof_time():
    '''returns the time to compute the proof of transaction in sec (cf. Wang et al.)'''
    return int((500 + 166)/1000)

def compute_number_data_bytes_per_bucket(nb_blocks_per_bucket, block_size):
    '''computes the size of the data stored in a bucket (size of one block * number of blocks in a bucket) (in bytes)'''

    data_bytes = nb_blocks_per_bucket * block_size
    return data_bytes

def compute_number_AES_blocks_per_bucket(data_bytes_per_bucket, AES_input_size):
    '''computes the number of AES blocks needed to encrypt all the data of one bucket'''

    nb_AES_blocks = math.ceil(data_bytes_per_bucket/AES_input_size)
    return nb_AES_blocks

def compute_nb_encrypted_data_bytes(nb_AES_blocks_per_bucket, AES_output_size):
    '''computes the size of data after encryption in one bucket'''
    
    nb_encrypted_data_bytes = nb_AES_blocks_per_bucket * AES_output_size
    return nb_encrypted_data_bytes

def compute_total_nb_bytes_per_bucket(nb_encrypted_data_bytes, tag_size, IV_size):
    '''computes the total size of a bucket (encrypted data + IV + tag)'''

    total_nb_bytes_per_bucket = nb_encrypted_data_bytes + tag_size + IV_size
    return total_nb_bytes_per_bucket

def compute_transfer_time_per_bucket(total_nb_bytes_per_bucket):
    '''computes the time needed to transfer one bucket (using numbers of Wang et al.)'''

    transfer_time_per_bucket = total_nb_bytes_per_bucket/(1000*10) #divide per 1000 for kiloByte and per 10 because of transfer per second (total in sec)
    return transfer_time_per_bucket

def compute_encryption_time_per_bucket(nb_AES_blocks_per_bucket):
    '''computes the needed time to encrpt the data of one bucket using AES (using numbers on AlgTest website)'''

    encryption_time = nb_AES_blocks_per_bucket * 9.05/1000 #9.05 is decryption time for one AES block in ms (here total in sec)
    return encryption_time

def compute_tag_time(nb_AES_blocks_per_bucket):
    '''computes the needed time to tag the encrypted data of one bucket using AES (using numbers on AlgTest website)'''

    tag_time = nb_AES_blocks_per_bucket * 9.05/1000 #9.05 is decryption time for one AES block in ms (here total in sec)
    return tag_time


def compute_read_per_bucket(N, block_size, nb_blocks_per_bucket, tag = False):
    '''computes the needed time to perform a read on one bucket: 
    transfer + decryption + read (not taken in account) + remove data (not taken in account) + encryption + tag + transfer back (in sec)
    tag is not always used as we don't tag in the poistions trees but inly in the data one'''

    AES_input_size = get_AES_input_size()
    AES_output_size = get_AES_output_size()
    tag_size = get_tag_size() if tag else 0
    IV_size = get_IV_size()

    data_bytes_per_bucket = compute_number_data_bytes_per_bucket(nb_blocks_per_bucket, block_size)
    nb_AES_blocks_per_bucket = compute_number_AES_blocks_per_bucket(data_bytes_per_bucket, AES_input_size)
    nb_encrypted_bytes_per_bucket = compute_nb_encrypted_data_bytes(nb_AES_blocks_per_bucket, AES_output_size)
    total_nb_bytes_per_bucket = compute_total_nb_bytes_per_bucket(nb_encrypted_bytes_per_bucket, tag_size, IV_size)

    transfer_time_per_bucket = compute_transfer_time_per_bucket(total_nb_bytes_per_bucket)
    encryption_time_per_bucket = compute_encryption_time_per_bucket(nb_AES_blocks_per_bucket)
    tag_time = compute_tag_time(nb_AES_blocks_per_bucket) if tag else 0

    read_time_per_bucket = 2*transfer_time_per_bucket + 2*encryption_time_per_bucket + 2*tag_time
    return transfer_time_per_bucket, encryption_time_per_bucket, read_time_per_bucket, total_nb_bytes_per_bucket

def compute_naive(N, block_size):
    '''computes the needed time to read in a naive way (in naive we don't remove the data but update it directly => no need to write)
    in naive, we data structure is not a tree but one big bucket of N blocks (N being the number of elements we store)'''

    nb_blocks_per_bucket = N
    encryption_time_per_bucket, transfer_time_per_bucket, naive_time, total_bytes_naive = compute_read_per_bucket(N, block_size, nb_blocks_per_bucket, True)

    return encryption_time_per_bucket, transfer_time_per_bucket, naive_time, total_bytes_naive 

def compute_read(N, block_size):
    '''computes the needed time to read a specific data in a tree structure, we need to read all bucket on a path (which corresponds to one bucket per level of the tree)'''

    number_of_buckets = compute_depth_of_tree(N) + 1
    nb_blocks_per_bucket = compute_nb_blocks_per_bucket(N)
    transfer_time_per_bucket, encryption_time_per_bucket, read_time_per_bucket, compute_total_nb_bytes_per_bucket = compute_read_per_bucket(N, block_size, nb_blocks_per_bucket, True)

    total_time = number_of_buckets * read_time_per_bucket
    total_bytes_read = compute_total_nb_bytes_per_bucket * number_of_buckets

    return total_time, total_bytes_read

def compute_nb_buckets_to_evict(depth):
    '''computes the number of buckets to evict when writing using ORAM: we write in the root and evict every level of the tree. To evict one level, we read two buckets in which we remove one block. 
    Then we write the removed block in one of the children. However, we need to read both children to hide in which we write.
    Hence, we read 6 nodes per level: two to be evicted and 2*2 children of previous level eviction. Finally, root and second level have less nodes and we retrieve all three of them. '''

    to_retrieve = 3 + 6*(depth-2)
    return to_retrieve

def compute_write(N, block_size):
    '''computes the needed time to write (and evict) using ORAM.
    Because we ignore the time needed to remove, write, update the actual data in a block, we can use the previous 'read' function (2 transfers + 2 encryption/decryption) to compute the eviction time.'''

    depth = compute_depth_of_tree(N)
    nb_buckets_to_evict = compute_nb_buckets_to_evict(depth)
    nb_blocks_per_bucket = compute_nb_blocks_per_bucket(N)

    eviction_per_bucket = compute_read_per_bucket(N, block_size, nb_blocks_per_bucket, True)[2]
    nb_bytes_per_bucket = compute_read_per_bucket(N, block_size, nb_blocks_per_bucket, True)[3]

    total_write = nb_buckets_to_evict * eviction_per_bucket + get_proof_time()
    total_bytes_evict = nb_buckets_to_evict * nb_bytes_per_bucket

    return total_write, total_bytes_evict

def compute_total_for_one_read_write(N, block_size):
    '''computes the needed time to retrieve data and update it in an ORAM tree once we know its position (one read + one write)'''
    
    total = compute_read(N, block_size)[0] + compute_write(N, block_size)[0]
    total_bytes = compute_read(N, block_size)[1] + compute_write(N, block_size)[1]

    return total, total_bytes

def retrieve_position(N):
    '''computes the needed time to retrieve the position of one data block when positions are stored in recursive tree ORAM: we need log(N) trees
    The size of a block should be able to contain the position in the next tree which can go up to the number of elements in the next tree. 
    As we combine two positions per block, one block should have this previous size times 2. 
    The last position tree has the same size as the data tree. Hence, its block size is just log(N)'''

    number_of_trees = math.ceil(math.log(N,2))
    retrieve_time = 0
    retrieve_bytes = 0 
    for t in range (0, number_of_trees):
        number_of_element = math.pow(2,t)
        next_nb_element = math.pow(2,t+1)
        block_size = math.ceil((math.log(next_nb_element,2)*2)/8)
        #print(block_size)
        retrieve_time += compute_total_for_one_read_write(number_of_element, block_size)[0]
        retrieve_bytes += compute_total_for_one_read_write(number_of_element, block_size)[1]
    
    number_of_element = math.pow(2,number_of_trees)
    block_size = math.ceil((math.log(number_of_element,2))/8)
    #print(block_size)
    retrieve_time += compute_total_for_one_read_write(number_of_element, block_size)[0]
    retrieve_bytes += compute_total_for_one_read_write(number_of_element, block_size)[1]
    
    return retrieve_time, retrieve_bytes 

def compute_for_a_precise_value(nb_households):

    total_naive = compute_naive(nb_households,4)

    total_pos = retrieve_position(nb_households)[0]
    total_data = compute_total_for_one_read_write(nb_households, 4)[0]
    total_recursive = total_pos + total_data 

    print("transfer data in naive for ",nb_households, " households: ", total_naive)
    print("transfer data in recursive for ",nb_households, " households: ", total_recursive)


if __name__ == '__main__':
    compute_for_a_precise_value(2000)


if __name__ == '__main__':
    compute_for_a_precise_value(50000)